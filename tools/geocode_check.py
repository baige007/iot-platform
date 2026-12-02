"""
天地图地理编码交叉校验工具。

用途：把仓库里的设备坐标与服务端地理编码结果对照，发现明显偏离的点。

关键前提（踩过的坑，别再踩一遍）：
    **User-Agent 不能是浏览器**。
    天地图的服务端 Key 会检测请求头，UA 里带 Mozilla 就判定为「浏览器在调服务端接口」，
    直接返回 403 {"code":301013,"msg":"权限类型错误",
                   "resolve":"Key权限类型为:服务器端，请使用服务器端访问！"}
    这个报错文案会让人误以为是 Key 类型配错了，实际只是 UA 不对。
    用 curl / Java / okhttp 之类非浏览器 UA 即可，这里固定写 curl/8.5.0。

另一个结论：**地理编码并不比看图准**。
它返回的是「关键字匹配到的 POI」，对带方位词或重名的关键词经常匹配到别处。
实测里「兰州新区经济合作局」被匹配到 179 公里外的甘南州，
「兰州新区体育公园」偏了 2 公里。所以它只适合做初筛和交叉验证，
最终坐标仍要落到 z=16 瓦片图上看一眼。

密钥从本地加密保险箱读取（tools/secrets.mjs），仓库里只有空模板：
    node tools/secrets.mjs materialize          # 还原 deploy/.env 等本地明文
    python tools/geocode_check.py              # 校验全部设备
    python tools/geocode_check.py --kw 甘肃财贸职业学院   # 查单个关键词
"""

import argparse
import json
import math
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def load_secret(key):
    """密钥不入库：优先读环境变量（start-all.bat 注入），其次读本地 deploy/.env。

    deploy/.env 由 `node tools/secrets.mjs materialize` 从加密保险箱还原，
    已被 .gitignore 排除。仓库里只有 .env.example 空模板。
    """
    value = os.environ.get(key, '').strip()
    if value:
        return value
    env_path = os.path.join(ROOT, 'deploy', '.env')
    try:
        with open(env_path, encoding='utf-8') as fh:
            for line in fh:
                m = re.match(r'^\s*' + re.escape(key) + r'\s*=\s*(.+)$', line)
                if m:
                    return m.group(1).strip()
    except OSError:
        pass
    return ''


# 服务端类型 Key（IP 白名单已绑定）。真实值只在本地保险箱里，不写入仓库。
TK = load_secret('TIANDITU_SERVER_KEY')
UA = 'curl/8.5.0'                          # 必须非浏览器 UA，见模块注释

CONTAINER = 'iot-mysql'
MYSQL_ROOT_PWD = load_secret('MYSQL_ROOT_PASSWORD')

# 关键词 → 设备 id。用设备名里的机构名去搜，而不是整条设备名
KEYWORDS = {
    1: '兰州中川国际机场',
    2: '兰州中川国际机场',
    3: '兰州新区公共资源交易中心',
    4: '兰州新区经济合作局',
    5: '兰州新区瑞岭名郡学校',
    6: '中国农业银行兰州新区支行',
    7: '栖霞湖公园',
    8: '兰州新区体育公园',
    9: '兰州电力科学研究院',
    10: '甘肃卫生职业学院附属医院',
}


def geocode(keyword: str):
    """调天地图正向地理编码，返回 (lng, lat, level) 或 (None, None, 错误信息)"""
    ds = json.dumps({'keyWord': keyword}, ensure_ascii=True, separators=(',', ':'))
    url = 'http://api.tianditu.gov.cn/geocoder?tk=' + TK + '&ds=' + urllib.parse.quote(ds, safe='')
    try:
        req = urllib.request.Request(url, headers={'User-Agent': UA})
        with urllib.request.urlopen(req, timeout=20) as r:
            data = json.loads(r.read().decode('utf-8'))
        if data.get('status') == '0':
            loc = data['location']
            return float(loc['lon']), float(loc['lat']), loc.get('level', '')
        return None, None, data.get('msg', 'unknown')
    except urllib.error.HTTPError as e:
        return None, None, f'HTTP {e.code}'
    except Exception as e:  # noqa: BLE001 网络问题直接返回文本，调用方决定怎么处理
        return None, None, type(e).__name__


def distance_m(lng1, lat1, lng2, lat2):
    """粗略平面距离。兰州纬度下 1° 经度 ≈ 89km，1° 纬度 ≈ 111km，够用了。"""
    dx = (lng1 - lng2) * 89000
    dy = (lat1 - lat2) * 111000
    return math.hypot(dx, dy)


def load_devices():
    """从容器里的 MySQL 读设备坐标，避免手工同步两份数据"""
    sql = ("SELECT CONCAT_WS(',', id, device_name, longitude, latitude) "
           "FROM dev_device WHERE del_flag = 0 ORDER BY id;")
    try:
        out = subprocess.run(
            ['docker', 'exec', CONTAINER, 'mysql', '-uroot', f'-p{MYSQL_ROOT_PWD}',
             '-N', '--default-character-set=utf8mb4', '-e', f'USE iot_platform; {sql}'],
            capture_output=True, text=True, timeout=60, encoding='utf-8')
    except FileNotFoundError:
        print('找不到 docker 命令，请先确认 Docker Desktop 已启动', file=sys.stderr)
        return []
    if out.returncode != 0:
        print('查询失败:', out.stderr.strip()[:200], file=sys.stderr)
        return []

    rows = []
    for line in out.stdout.strip().splitlines():
        parts = line.split(',')
        if len(parts) < 4:
            continue
        rows.append({
            'id': int(parts[0]),
            'name': ','.join(parts[1:-2]),
            'lng': float(parts[-2]),
            'lat': float(parts[-1]),
        })
    return rows


def main():
    ap = argparse.ArgumentParser(description='天地图地理编码交叉校验')
    ap.add_argument('--kw', help='只查一个关键词，不比对设备')
    args = ap.parse_args()

    if not TK:
        sys.exit('未找到 TIANDITU_SERVER_KEY。请先双击 start-all.bat，'
                 '或执行 `node tools/secrets.mjs materialize` 还原本地密钥，'
                 '再设置该环境变量后重试。仓库内不含任何真实 Key。')
    if not MYSQL_ROOT_PWD:
        sys.exit('未找到 MYSQL_ROOT_PASSWORD，同上：先还原本地密钥保险箱。')

    if args.kw:
        lng, lat, info = geocode(args.kw)
        if lng is None:
            print(f'失败: {info}')
        else:
            print(f'{args.kw} -> {lng:.6f}, {lat:.6f}  ({info})')
        return

    devices = load_devices()
    if not devices:
        print('没读到设备，退出')
        return

    print(f'{"id":>3} {"设备名":30s} {"库内坐标":22s} {"地理编码":22s} {"偏差":>8s}  判定')
    print('-' * 104)

    suspicious = []
    for d in devices:
        kw = KEYWORDS.get(d['id'])
        if not kw:
            continue
        lng, lat, info = geocode(kw)
        time.sleep(0.4)  # 免费配额有限，别打太密

        if lng is None:
            print(f'{d["id"]:>3} {d["name"][:28]:30s} {d["lng"]:.6f},{d["lat"]:.6f}   '
                  f'{"查询失败: " + info:22s}')
            continue

        diff = distance_m(d['lng'], d['lat'], lng, lat)
        if diff > 1000:
            verdict = f'⚠ 冲突 {diff / 1000:.1f}km，以图读值为准'
            suspicious.append((d['id'], d['name'], kw, diff))
        elif diff > 300:
            verdict = f'偏差偏大 {diff:.0f}m，建议看图确认'
            suspicious.append((d['id'], d['name'], kw, diff))
        else:
            verdict = f'一致 {diff:.0f}m'

        print(f'{d["id"]:>3} {d["name"][:28]:30s} {d["lng"]:.6f},{d["lat"]:.6f}   '
              f'{lng:.6f},{lat:.6f}   {diff:>7.0f}m  {verdict}')

    if suspicious:
        print('\n需要人工看图复核的点：')
        for i, name, kw, diff in suspicious:
            print(f'  #{i} {name}  (关键词「{kw}」偏差 {diff:.0f}m)')


if __name__ == '__main__':
    main()
