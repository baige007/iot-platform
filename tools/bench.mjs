/**
 * 网关压测器（可重复执行）。
 *
 * 用法：
 *   node tools/bench.mjs --smoke     # 冒烟：登录 + 每个接口 c=10 跑 2 秒
 *   node tools/bench.mjs             # 全量：每个接口跑 1/10/30/50/100 并发，每轮 5 秒
 *
 * 设计要点：
 *  1. 走真实登录链路（SM2 加密口令 + 滑块 ticket），不用伪造 JWT——
 *     这样压测流量和真实用户完全同构，网关的验签 / Redis 白名单开销都算进去了。
 *  2. 只压 GET 读接口，不碰任何写接口，压测过程不产生业务数据。
 *  3. 业务失败是 HTTP 200 + body.code != 0，所以必须解析响应体判成功，
 *     只数 HTTP 200 会把失败请求算成成功。
 *  4. 每个 worker 各自循环发请求直到时间到，是「固定并发」模型，
 *     不是「固定总量」模型，能真实反映饱和时的延迟退化。
 *
 * 依赖：frontend/node_modules/sm-crypto（前端已装）、Node 18+（用内置 fetch）、docker CLI。
 */
import { createRequire } from 'node:module';
import { execFileSync } from 'node:child_process';
import { readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const require = createRequire(import.meta.url);
const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
// sm-crypto 装在前端工程里，tools/ 目录找不到它，按绝对路径加载
const { sm2 } = require(path.join(ROOT, 'frontend', 'node_modules', 'sm-crypto'));
const GATEWAY = process.env.GATEWAY || 'http://127.0.0.1:9000';
const SMOKE = process.argv.includes('--smoke');
const USER = process.env.BENCH_USER || 'admin';
// 演示口令只在 sql/02-data.sql 的账号注释里出现一次；运行时解析，
// 既不把口令硬编码进压测脚本，也避免字面上被任何脱敏/改写规则影响。
function seedPassword(username) {
  const sql = readFileSync(path.join(ROOT, 'sql', '02-data.sql'), 'utf8');
  const m = sql.match(new RegExp('--[^\\n]*' + username + '\\s*/\\s*(\\S+)'));
  if (!m) throw new Error(`sql/02-data.sql 里找不到账号 ${username} 的口令`);
  return m[1];
}
const PASSWORD = process.env.BENCH_PASS || seedPassword(USER);

// Redis 密码从 deploy/.env 读，避免在脚本里再存一份
function redisPassword() {
  try {
    const env = readFileSync(path.join(ROOT, 'deploy', '.env'), 'utf8');
    const m = env.match(/^REDIS_PASSWORD=(.+)$/m);
    if (m) return m[1].trim();
  } catch { /* 下面用兜底 */ }
  return process.env.REDIS_PASSWORD || '';
}
const REDIS_PWD = redisPassword();

/* ---------------- 登录 ---------------- */

async function request(method, urlPath, body) {
  const res = await fetch(GATEWAY + urlPath, {
    method,
    headers: { 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await res.text();
  let json = null;
  try { json = JSON.parse(text); } catch { /* 非 JSON（如 CSV） */ }
  return { status: res.status, json, text };
}

function encryptPassword(plain, publicKey) {
  // sm-crypto 的 doEncrypt 返回 C1(无 04 前缀)||C3||C2，BouncyCastle 要 04||C1||C3||C2
  const cipher = sm2.doEncrypt(plain, publicKey, 1);
  const msgBytes = Buffer.byteLength(plain, 'utf8');
  const withoutPrefix = 192 + msgBytes * 2;
  const withPrefix = withoutPrefix + 2;
  if (cipher.length === withPrefix) return cipher;
  if (cipher.length === withoutPrefix) return '04' + cipher;
  throw new Error(`SM2 密文长度异常: ${cipher.length}, 期望 ${withoutPrefix} 或 ${withPrefix}`);
}

function readCaptchaAnswer(captchaId) {
  const out = execFileSync('docker', [
    'exec', 'iot-redis', 'redis-cli', '-a', REDIS_PWD, '--no-auth-warning',
    'GET', `iot:auth:captcha:${captchaId}`,
  ], { encoding: 'utf8' });
  const answer = out.trim();
  if (!/^\d+$/.test(answer)) {
    throw new Error(`读不到滑块答案（key=iot:auth:captcha:${captchaId}），redis 返回: ${JSON.stringify(answer)}`);
  }
  return Number(answer);
}

async function login() {
  const pk = await request('GET', '/api/v1/auth/public-key');
  const publicKey = pk.json?.data?.publicKey;
  if (!publicKey) throw new Error('取 SM2 公钥失败: ' + pk.text);

  const passwordCipher = encryptPassword(PASSWORD, publicKey);

  const cap = await request('GET', '/api/v1/auth/captcha');
  const captchaId = cap.json?.data?.captchaId;
  if (!captchaId) throw new Error('取验证码失败: ' + cap.text);

  const x = readCaptchaAnswer(captchaId);
  const ver = await request('POST', '/api/v1/auth/captcha/verify',
    { captchaId, x, duration: 320 });
  const ticket = ver.json?.data?.ticket;
  if (!ticket) throw new Error('滑块校验失败: ' + ver.text);

  const lg = await request('POST', '/api/v1/auth/login',
    { username: USER, password: passwordCipher, captchaTicket: ticket });
  if (lg.json?.code !== 0 || !lg.json?.data?.token) {
    throw new Error('登录失败: ' + lg.text);
  }
  return lg.json.data;
}

/* ---------------- 压测 ---------------- */

function pct(sorted, p) {
  if (sorted.length === 0) return 0;
  const idx = Math.min(sorted.length - 1, Math.ceil((p / 100) * sorted.length) - 1);
  return sorted[idx];
}

function round(v, n = 2) { return Math.round(v * 10 ** n) / 10 ** n; }

async function bench(target, token, concurrency, seconds) {
  const lat = [];
  let ok = 0, bizFail = 0, httpFail = 0, netFail = 0, bytes = 0;
  const statusCodes = new Map();
  const isCsv = target.path.includes('/export');
  const deadline = performance.now() + seconds * 1000;
  const t0 = performance.now();

  const worker = async () => {
    while (performance.now() < deadline) {
      const start = performance.now();
      try {
        const res = await fetch(GATEWAY + target.path, {
          headers: { Authorization: 'Bearer ' + token },
        });
        const text = await res.text();
        const dt = performance.now() - start;
        lat.push(dt);
        bytes += Buffer.byteLength(text, 'utf8');
        statusCodes.set(res.status, (statusCodes.get(res.status) || 0) + 1);
        if (res.status !== 200) {
          httpFail++;
        } else if (isCsv) {
          ok++;   // CSV 无 code 字段，HTTP 200 即成功
        } else {
          let code = null;
          try { code = JSON.parse(text).code; } catch { /* 解析不了按失败算 */ }
          if (code === 0) ok++; else bizFail++;
        }
      } catch {
        lat.push(performance.now() - start);
        netFail++;
        statusCodes.set('NET_ERR', (statusCodes.get('NET_ERR') || 0) + 1);
      }
    }
  };

  await Promise.all(Array.from({ length: concurrency }, worker));
  const elapsed = (performance.now() - t0) / 1000;
  const sorted = lat.sort((a, b) => a - b);
  const total = ok + bizFail + httpFail + netFail;
  const sum = sorted.reduce((a, b) => a + b, 0);

  return {
    api: target.name,
    path: target.path,
    concurrency,
    seconds: round(elapsed, 2),
    requests: total,
    success: ok,
    bizFail,
    httpFail,
    netFail,
    errorRate: round((total - ok) / (total || 1) * 100, 2),
    qps: round(ok / elapsed, 1),
    avgMs: round(sum / (sorted.length || 1)),
    p50Ms: round(pct(sorted, 50)),
    p95Ms: round(pct(sorted, 95)),
    p99Ms: round(pct(sorted, 99)),
    maxMs: round(sorted[sorted.length - 1] || 0),
    respKB: round(bytes / 1024 / (total || 1), 2),
    statusCodes: Object.fromEntries(statusCodes),
  };
}

const TARGETS = [
  { name: '设备分页（多表关联+enrich）', path: '/api/v1/devices?pageNum=1&pageSize=20' },
  { name: '设备统计（Redis 缓存）',       path: '/api/v1/devices/stats' },
  { name: '设备地图点位',                 path: '/api/v1/devices/map' },
  { name: '告警分页（4 表 LEFT JOIN）',   path: '/api/v1/alarms?pageNum=1&pageSize=20' },
  { name: '告警趋势（GROUP BY 聚合）',    path: '/api/v1/alarms/trend?days=7' },
  { name: '当前用户（网关鉴权基线）',     path: '/api/v1/auth/me' },
  { name: '设备台账 CSV 导出',            path: '/api/v1/devices/export' },
];

async function main() {
  const profile = await login();
  console.log(`登录成功: ${profile.username} / ${profile.roles.join(',')} / token 有效期 ${profile.expiresIn}s`);
  console.log(`目标: ${GATEWAY}  模式: ${SMOKE ? 'SMOKE' : 'FULL'}\n`);

  const levels = SMOKE ? [10] : [1, 10, 30, 50, 100];
  const seconds = SMOKE ? 2 : 5;
  const results = [];

  for (const target of TARGETS) {
    for (const c of levels) {
      // 每轮之间留 300ms，让上一轮的连接与 GC 收敛，避免把尾部延迟算进下一轮
      await new Promise(r => setTimeout(r, 300));
      const r = await bench(target, profile.token, c, seconds);
      results.push(r);
      console.log(
        `${target.name.padEnd(26)} c=${String(c).padStart(3)}  ` +
        `QPS=${String(r.qps).padStart(7)}  p50=${String(r.p50Ms).padStart(6)}ms  ` +
        `p95=${String(r.p95Ms).padStart(7)}ms  p99=${String(r.p99Ms).padStart(7)}ms  ` +
        `err=${r.errorRate}%  n=${r.requests}`
      );
    }
  }

  const out = {
    generatedAt: new Date().toISOString(),
    gateway: GATEWAY,
    user: USER,
    mode: SMOKE ? 'smoke' : 'full',
    levels,
    secondsPerRound: seconds,
    note: '固定并发模型；只压 GET 读接口；成功判定同时看 HTTP 200 与 body.code==0（CSV 除外）',
    results,
  };
  const jsonPath = path.join(ROOT, 'docs', SMOKE ? 'bench-smoke.json' : 'bench-result.json');
  writeFileSync(jsonPath, JSON.stringify(out, null, 2), 'utf8');

  if (!SMOKE) {
    const header = 'api,concurrency,seconds,requests,success,bizFail,httpFail,netFail,errorRate,qps,avgMs,p50Ms,p95Ms,p99Ms,maxMs,respKB';
    const lines = results.map(r => [
      `"${r.api}"`, r.concurrency, r.seconds, r.requests, r.success, r.bizFail,
      r.httpFail, r.netFail, r.errorRate, r.qps, r.avgMs, r.p50Ms, r.p95Ms,
      r.p99Ms, r.maxMs, r.respKB,
    ].join(','));
    writeFileSync(path.join(ROOT, 'docs', 'bench-result.csv'),
      [header, ...lines].join('\n') + '\n', 'utf8');
  }
  console.log(`\n结果已写入 ${jsonPath}`);
}

main().catch(e => { console.error('压测失败:', e.message); process.exit(1); });
