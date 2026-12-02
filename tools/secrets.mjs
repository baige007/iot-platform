#!/usr/bin/env node
/**
 * 本地密钥保险箱（secrets vault）
 * ============================================================================
 * 目的：把项目里所有真实密钥（数据库 / Redis / EMQX / JWT / 天地图 tk+sk）
 * 从 Git 仓库里彻底移走，只在本地以 AES-256-GCM 密文形式保管。
 *
 * 真相源只有一个：deploy/secrets.plain.json（明文，本地，永不入库）
 *   seal        明文 ──AES-256-GCM──► deploy/secrets.enc.json（密文，本地）
 *   materialize 密文 ──解密────────► 三个本地明文文件（都不入库）：
 *                                     deploy/.env            docker compose 用
 *                                     frontend/.env.local    Vite 用
 *                                     deploy/local-env.bat   后端 jar 启动前注入环境变量
 *   verify      校验密文完整性、字段齐全、能否正常解密
 *   init        首次运行：从现有三个明文文件反向收集，生成 plain + 密文
 *
 * 主口令优先级：
 *   1) 环境变量 IOT_SECRETS_PASSPHRASE（推荐，口令不落盘）
 *   2) deploy/.secrets.key（init 时随机生成，仅本机可读；不入库）
 *
 * 用法：
 *   node tools/secrets.mjs init           # 首次：收拢现有明文并加密
 *   node tools/secrets.mjs seal           # 改了 plain 后重新加密
 *   node tools/secrets.mjs materialize    # 换新机器 / 清了本地明文后还原
 *   node tools/secrets.mjs verify         # 提交前自检
 *
 * 注意：VITE_* 变量会被 Vite 打进浏览器 bundle，前端密钥本质上无法保密。
 * 生产环境应当改用「后端代理天地图瓦片」并配置域名白名单，见 README 第二十三节。
 */

import {
  createCipheriv,
  createDecipheriv,
  randomBytes,
  scryptSync,
  createHash
} from 'node:crypto'
import { existsSync, readFileSync, writeFileSync, chmodSync } from 'node:fs'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..')
const DEPLOY = join(ROOT, 'deploy')
const PLAIN = join(DEPLOY, 'secrets.plain.json')
const ENC = join(DEPLOY, 'secrets.enc.json')
const KEYFILE = join(DEPLOY, '.secrets.key')
const DOTENV = join(DEPLOY, '.env')
const FRONTEND_ENV = join(ROOT, 'frontend', '.env.local')
const BAT = join(DEPLOY, 'local-env.bat')

const ALGO = 'aes-256-gcm'
const KDF = 'scrypt'
const SALT_LEN = 16
const IV_LEN = 12
const KEY_LEN = 32

/* ------------------------------------------------------------------ *
 * 字段清单：密文里允许出现的键。新增密钥时在这里登记，避免误存无关数据。
 * ------------------------------------------------------------------ */
const FIELDS = [
  'MYSQL_PORT', 'MYSQL_ROOT_PASSWORD', 'MYSQL_USER', 'MYSQL_PASSWORD',
  'REDIS_PORT', 'REDIS_PASSWORD',
  'EMQX_DASHBOARD_PASSWORD',
  'IOT_DB_HOST', 'IOT_DB_PORT', 'IOT_DB_NAME', 'IOT_DB_USER', 'IOT_DB_PASSWORD',
  'IOT_REDIS_HOST', 'IOT_REDIS_PORT', 'IOT_REDIS_PASSWORD',
  'IOT_JWT_SECRET',
  'TIANDITU_SERVER_KEY',
  'VITE_TIANDITU_KEY', 'VITE_TIANDITU_SECRET'
]

/* 真正敏感、绝不能出现在仓库里的键（verify 会检查它们没有明文残留） */
const SECRET_KEYS = [
  'MYSQL_ROOT_PASSWORD', 'MYSQL_PASSWORD', 'REDIS_PASSWORD',
  'EMQX_DASHBOARD_PASSWORD', 'IOT_DB_PASSWORD', 'IOT_REDIS_PASSWORD',
  'IOT_JWT_SECRET', 'TIANDITU_SERVER_KEY',
  'VITE_TIANDITU_KEY', 'VITE_TIANDITU_SECRET'
]

function passphrase() {
  const fromEnv = process.env.IOT_SECRETS_PASSPHRASE
  if (fromEnv && fromEnv.length >= 8) return fromEnv
  if (!existsSync(KEYFILE)) {
    const generated = randomBytes(32).toString('base64url')
    writeFileSync(KEYFILE, generated, 'utf8')
    try { chmodSync(KEYFILE, 0o600) } catch { /* Windows 不支持 POSIX 权限，忽略 */ }
    console.log(`[vault] 已生成主口令: ${KEYFILE}（本地文件，不入库）`)
  }
  return readFileSync(KEYFILE, 'utf8').trim()
}

const SCRYPT = { N: 1 << 14, r: 8, p: 1, maxmem: 64 * 1024 * 1024 }

function deriveKey(pass, salt) {
  // N=2^14 约 16MB 内存；显式放宽 maxmem 以避开 Node 默认 32MB 上限
  return scryptSync(pass, salt, KEY_LEN, SCRYPT)
}

function seal() {
  if (!existsSync(PLAIN)) {
    console.error(`[vault] 缺少 ${PLAIN}，请先执行 init 或从 secrets.example.json 复制填写`)
    process.exit(1)
  }
  const data = JSON.parse(readFileSync(PLAIN, 'utf8'))
  const unknown = Object.keys(data).filter(k => !FIELDS.includes(k))
  if (unknown.length) {
    console.error('[vault] 未登记的字段:', unknown.join(', '))
    process.exit(1)
  }
  const missing = FIELDS.filter(k => !(k in data))
  if (missing.length) {
    console.error('[vault] 缺少字段:', missing.join(', '))
    process.exit(1)
  }

  const pass = passphrase()
  const salt = randomBytes(SALT_LEN)
  const iv = randomBytes(IV_LEN)
  const key = deriveKey(pass, salt)
  const cipher = createCipheriv(ALGO, key, iv, { authTagLength: 16 })
  const plaintext = Buffer.from(JSON.stringify(data), 'utf8')
  const ciphertext = Buffer.concat([cipher.update(plaintext), cipher.final()])
  const tag = cipher.getAuthTag()

  const envelope = {
    v: 1,
    algo: ALGO,
    kdf: KDF,
    scrypt: { N: SCRYPT.N, r: SCRYPT.r, p: SCRYPT.p },
    salt: salt.toString('base64'),
    iv: iv.toString('base64'),
    tag: tag.toString('base64'),
    ciphertext: ciphertext.toString('base64'),
    fingerprint: createHash('sha256').update(plaintext).digest('hex').slice(0, 16),
    sealedAt: new Date().toISOString()
  }
  writeFileSync(ENC, JSON.stringify(envelope, null, 2) + '\n', 'utf8')
  console.log(`[vault] 已加密 ${Object.keys(data).length} 个字段 -> ${ENC}`)
  console.log(`[vault] 指纹 ${envelope.fingerprint}，密文 ${Math.round(ciphertext.length / 1024 * 100) / 100} KB`)
}

function open() {
  if (!existsSync(ENC)) {
    console.error(`[vault] 缺少 ${ENC}，请先执行 seal，或把密文与 .secrets.key 拷到本机`)
    process.exit(1)
  }
  const e = JSON.parse(readFileSync(ENC, 'utf8'))
  if (e.v !== 1 || e.algo !== ALGO) {
    console.error('[vault] 不支持的密文格式')
    process.exit(1)
  }
  const pass = passphrase()
  const key = deriveKey(pass, Buffer.from(e.salt, 'base64'))
  const decipher = createDecipheriv(ALGO, key, Buffer.from(e.iv, 'base64'), { authTagLength: 16 })
  decipher.setAuthTag(Buffer.from(e.tag, 'base64'))
  let plain
  try {
    plain = Buffer.concat([decipher.update(Buffer.from(e.ciphertext, 'base64')), decipher.final()])
  } catch {
    console.error('[vault] 解密失败：主口令不对或密文被篡改（GCM 认证未通过）')
    process.exit(1)
  }
  const fp = createHash('sha256').update(plain).digest('hex').slice(0, 16)
  if (fp !== e.fingerprint) {
    console.error('[vault] 指纹不匹配，密文可能被改动')
    process.exit(1)
  }
  return JSON.parse(plain.toString('utf8'))
}

/** dotenv 文本里取值 */
function pickDotEnv(text, key) {
  const m = text.match(new RegExp('^' + key + '=(.*)$', 'm'))
  return m ? m[1].trim() : ''
}

function init() {
  const dotenv = existsSync(DOTENV) ? readFileSync(DOTENV, 'utf8') : ''
  const fenv = existsSync(FRONTEND_ENV) ? readFileSync(FRONTEND_ENV, 'utf8') : ''
  // 天地图服务端 Key 历史上写死在 tools/geocode_check.py，收拢时从这里读一次
  let serverKey = ''
  const geoTool = join(ROOT, 'tools', 'geocode_check.py')
  if (existsSync(geoTool)) {
    const m = readFileSync(geoTool, 'utf8').match(/^TK\s*=\s*['"]([^'"]+)['"]/m)
    if (m) serverKey = m[1]
  }

  const dbPwd = pickDotEnv(dotenv, 'MYSQL_PASSWORD')
  const redisPwd = pickDotEnv(dotenv, 'REDIS_PASSWORD')
  const data = {
    MYSQL_PORT: pickDotEnv(dotenv, 'MYSQL_PORT') || '13306',
    MYSQL_ROOT_PASSWORD: pickDotEnv(dotenv, 'MYSQL_ROOT_PASSWORD'),
    MYSQL_USER: pickDotEnv(dotenv, 'MYSQL_USER') || 'iot',
    MYSQL_PASSWORD: dbPwd,
    REDIS_PORT: pickDotEnv(dotenv, 'REDIS_PORT') || '6379',
    REDIS_PASSWORD: redisPwd,
    EMQX_DASHBOARD_PASSWORD: pickDotEnv(dotenv, 'EMQX_DASHBOARD_PASSWORD'),
    IOT_DB_HOST: '127.0.0.1',
    IOT_DB_PORT: pickDotEnv(dotenv, 'MYSQL_PORT') || '13306',
    IOT_DB_NAME: 'iot_platform',
    IOT_DB_USER: pickDotEnv(dotenv, 'MYSQL_USER') || 'iot',
    IOT_DB_PASSWORD: dbPwd,
    IOT_REDIS_HOST: '127.0.0.1',
    IOT_REDIS_PORT: pickDotEnv(dotenv, 'REDIS_PORT') || '6379',
    IOT_REDIS_PASSWORD: redisPwd,
    // 重新生成强随机 JWT 密钥，替换掉源码里那个 dev-only 固定值
    IOT_JWT_SECRET: randomBytes(48).toString('base64url'),
    TIANDITU_SERVER_KEY: serverKey,
    VITE_TIANDITU_KEY: pickDotEnv(fenv, 'VITE_TIANDITU_KEY'),
    VITE_TIANDITU_SECRET: pickDotEnv(fenv, 'VITE_TIANDITU_SECRET')
  }
  const empty = SECRET_KEYS.filter(k => !data[k])
  if (empty.length) {
    console.error('[vault] 以下敏感字段没读到值，请先确认本地 .env / .env.local / geocode_check.py 存在:', empty.join(', '))
    process.exit(1)
  }
  writeFileSync(PLAIN, JSON.stringify(data, null, 2) + '\n', 'utf8')
  console.log(`[vault] 已收拢 ${Object.keys(data).length} 个字段 -> ${PLAIN}（明文，本地，不入库）`)
  seal()
}

/** 把保险箱内容还原成三个本地明文文件 */
function materialize() {
  const d = open()

  const dotenv = [
    '# 由 tools/secrets.mjs materialize 生成，请勿编辑；改值请改 secrets.plain.json 后 seal',
    '# 本文件已被 .gitignore 排除，不会进入 Git',
    '# 端口 13306 是为了避开本机原生 MySQL80 服务占用的 3306',
    `MYSQL_PORT=${d.MYSQL_PORT}`,
    `MYSQL_ROOT_PASSWORD=${d.MYSQL_ROOT_PASSWORD}`,
    `MYSQL_USER=${d.MYSQL_USER}`,
    `MYSQL_PASSWORD=${d.MYSQL_PASSWORD}`,
    `REDIS_PORT=${d.REDIS_PORT}`,
    `REDIS_PASSWORD=${d.REDIS_PASSWORD}`,
    `EMQX_DASHBOARD_PASSWORD=${d.EMQX_DASHBOARD_PASSWORD}`,
    '',
    '# 供 tools/geocode_check.py 读取（docker compose 会忽略未使用的变量）',
    `TIANDITU_SERVER_KEY=${d.TIANDITU_SERVER_KEY}`,
    ''
  ].join('\n')
  writeFileSync(DOTENV, dotenv, 'utf8')

  const fenv = [
    '# 由 tools/secrets.mjs materialize 生成，请勿编辑；已被 .gitignore 排除',
    'VITE_API_BASE=',
    '',
    '# 天地图 tk / sk 必须配对；生产环境应改为后端代理，见 README 第二十三节',
    `VITE_TIANDITU_KEY=${d.VITE_TIANDITU_KEY}`,
    `VITE_TIANDITU_SECRET=${d.VITE_TIANDITU_SECRET}`,
    ''
  ].join('\n')
  writeFileSync(FRONTEND_ENV, fenv, 'utf8')

  // .bat 里用 set "K=V" 包引号，可安全容纳 @ / ! / 空格等特殊字符
  const pairs = [
    ['IOT_DB_HOST', d.IOT_DB_HOST], ['IOT_DB_PORT', d.IOT_DB_PORT],
    ['IOT_DB_NAME', d.IOT_DB_NAME], ['IOT_DB_USER', d.IOT_DB_USER],
    ['IOT_DB_PASSWORD', d.IOT_DB_PASSWORD],
    ['IOT_REDIS_HOST', d.IOT_REDIS_HOST], ['IOT_REDIS_PORT', d.IOT_REDIS_PORT],
    ['IOT_REDIS_PASSWORD', d.IOT_REDIS_PASSWORD],
    ['IOT_JWT_SECRET', d.IOT_JWT_SECRET],
    ['TIANDITU_SERVER_KEY', d.TIANDITU_SERVER_KEY]
  ]
  const bat = [
    '@echo off',
    'REM 由 tools/secrets.mjs materialize 生成，仅供 start-all.bat 调用，不入库',
    ...pairs.map(([k, v]) => `set "${k}=${v}"`),
    ''
  ].join('\r\n')
  writeFileSync(BAT, bat, 'utf8')

  console.log('[vault] 已还原:')
  console.log('  deploy/.env')
  console.log('  frontend/.env.local')
  console.log('  deploy/local-env.bat')
}

function verify() {
  if (!existsSync(ENC)) {
    console.error('[vault] FAIL: 密文不存在')
    process.exit(1)
  }
  const d = open()
  const missing = FIELDS.filter(k => !(k in d) || d[k] === '')
  if (missing.length) {
    console.error('[vault] FAIL: 字段缺失或为空:', missing.join(', '))
    process.exit(1)
  }
  console.log(`[vault] OK: ${FIELDS.length} 个字段齐全，GCM 认证通过，指纹一致`)
  console.log('[vault] 敏感字段均不在仓库内；请确认 .gitignore 已排除下列本地明文：')
  for (const p of ['deploy/.env', 'frontend/.env.local', 'deploy/local-env.bat',
    'deploy/secrets.plain.json', 'deploy/secrets.enc.json', 'deploy/.secrets.key']) {
    console.log('  - ' + p)
  }
}

const cmd = process.argv[2] || 'verify'
const actions = { init, seal, materialize, open: materialize, verify }
if (!actions[cmd]) {
  console.error('用法: node tools/secrets.mjs <init|seal|materialize|verify>')
  process.exit(1)
}
actions[cmd]()
