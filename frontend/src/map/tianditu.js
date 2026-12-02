/**
 * 天地图接入参数。
 *
 * <h3>为什么需要两个参数</h3>
 * 2024 年起天地图要求 <b>tk（应用 Key）+ sk（安全密钥）</b> 同时携带：
 * <ul>
 *   <li>只带 tk → {@code 301020 安全校验 sk 码错误或丢失}</li>
 *   <li>tk 本身写错 → {@code 301001 非法key}</li>
 * </ul>
 * 两个错误码看着像同一类问题，其实指向不同原因，排查时先看 code 能省很多时间。
 *
 * <h3>坐标系</h3>
 * 天地图是 CGCS2000，与 GPS 的 WGS84 差异在厘米级，设备上报的经纬度
 * <b>直接按 [lat, lng] 上图，不做任何纠偏</b>。
 * 若换成高德（GCJ-02），必须做 WGS84→GCJ-02 转换，否则点位会偏 300–500 米。
 */
const KEY = import.meta.env.VITE_TIANDITU_KEY || ''
const SECRET = import.meta.env.VITE_TIANDITU_SECRET || ''

/** 是否已配置密钥。没配时地图降级为提示，而不是发一堆 403 请求 */
export const tiandituReady = Boolean(KEY && SECRET)

/**
 * 天地图支持的图层。键名对应 WMTS 的 LAYER 参数，`_w` 后缀表示经纬度投影（Web 墨卡托）。
 */
export const TIANDITU_LAYERS = {
  /** 矢量底图 */
  vec: { layer: 'vec', name: '矢量底图' },
  /** 矢量注记（道路、地名，叠在底图上面一层） */
  cva: { layer: 'cva', name: '矢量注记' },
  /** 影像底图 */
  img: { layer: 'img', name: '影像底图' },
  /** 影像注记 */
  cia: { layer: 'cia', name: '影像注记' }
}

/**
 * 拼出 Leaflet 可直接用的瓦片地址模板。
 *
 * @param {'vec'|'cva'|'img'|'cia'} type 图层类型
 * @returns {string} 含 {s}/{z}/{x}/{y} 占位符的 URL
 */
export function tiandituTileUrl(type) {
  const layer = TIANDITU_LAYERS[type]?.layer || 'vec'
  const params = [
    'SERVICE=WMTS',
    'REQUEST=GetTile',
    'VERSION=1.0.0',
    `LAYER=${layer}`,
    'STYLE=default',
    'TILEMATRIXSET=w',
    'FORMAT=tiles',
    'TILEMATRIX={z}',
    'TILEROW={y}',
    'TILECOL={x}',
    `tk=${KEY}`,
    `sk=${SECRET}`
  ]
  return `https://t{s}.tianditu.gov.cn/${layer}_w/wmts?${params.join('&')}`
}

/** 瓦片服务器编号，t0 – t7 轮询，分散单域名并发限制 */
export const TIANDITU_SUBDOMAINS = ['0', '1', '2', '3', '4', '5', '6', '7']

/** 版权声明。政务/涉密项目里这一行不能省，评审会看数据来源 */
export const TIANDITU_ATTRIBUTION = '© 天地图 · 国家基础地理信息中心'
