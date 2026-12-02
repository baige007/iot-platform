import L from 'leaflet'
import 'leaflet/dist/leaflet.css'
import 'leaflet.markercluster'
import 'leaflet.markercluster/dist/MarkerCluster.css'
import 'leaflet.markercluster/dist/MarkerCluster.Default.css'

import { MapProvider, DeviceState } from './MapProvider.js'
import {
  tiandituTileUrl,
  tiandituReady,
  TIANDITU_SUBDOMAINS,
  TIANDITU_ATTRIBUTION
} from './tianditu.js'

/** 状态配色。红=报警、绿=正常、灰=离线，与中文语境一致（涨红跌绿不适用于状态） */
const COLORS = {
  [DeviceState.NORMAL]: '#12b76a',
  [DeviceState.ALARM]: '#f04438',
  [DeviceState.OFFLINE]: '#98a2b3'
}

const LABELS = {
  [DeviceState.NORMAL]: '正常',
  [DeviceState.ALARM]: '报警',
  [DeviceState.OFFLINE]: '离线'
}

/**
 * 天地图实现（Leaflet + WMTS 瓦片）。
 *
 * <h3>为什么用 Leaflet 而不是天地图官方 JS API</h3>
 * 官方 API 把地图实例封装得很死：自定义底图配色、自定义聚合、事件命名都受限，
 * 出了问题也不好查。Leaflet 生态成熟、源码可读，`markercluster` 现成可用。
 * 代价是要自己拼 WMTS 地址——但那只是十几个字符串参数，一次写对就不用再管。
 *
 * <h3>性能约定</h3>
 * 超过 800 个点位时不要一次性全量灌入，应按当前视口 bbox 请求后端。
 * 本实现在 2000 点以内（配合聚合）仍然流畅，再多就要换成 canvas 渲染或服务端聚合。
 */
export class TiandituProvider extends MapProvider {

  constructor() {
    super()
    this.map = null
    this.baseLayer = null
    this.annoLayer = null
    this.markerLayer = null
    /** @type {Map<string, L.Marker>} */
    this.markers = new Map()
    this.devices = []
    this.resizeObserver = null
    this.onMarkerClick = null
  }

  init(container, options = {}) {
    if (!tiandituReady) {
      throw new Error('天地图密钥未配置：请在 .env.local 里填写 VITE_TIANDITU_KEY 与 VITE_TIANDITU_SECRET')
    }

    this.map = L.map(container, {
      center: options.center || [36.5214, 103.7123],
      zoom: options.zoom ?? 13,
      minZoom: 3,
      maxZoom: 18,
      zoomControl: false,
      attributionControl: true,
      // 点位多时用 canvas 渲染，比每个 marker 一个 DOM 节点省一个数量级
      preferCanvas: true
    })

    L.control.zoom({ position: 'bottomright' }).addTo(this.map)
    L.control.scale({ position: 'bottomleft', imperial: false }).addTo(this.map)

    const tileOptions = {
      subdomains: TIANDITU_SUBDOMAINS,
      minZoom: 3,
      maxZoom: 18,
      keepBuffer: 2,
      attribution: TIANDITU_ATTRIBUTION
    }

    // 矢量底图 + 矢量注记分两层加载：注记单独一层才能只关地名保留底图
    this.baseLayer = L.tileLayer(tiandituTileUrl('vec'), {
      ...tileOptions,
      className: 'tdt-base'
    }).addTo(this.map)

    this.annoLayer = L.tileLayer(tiandituTileUrl('cva'), {
      ...tileOptions,
      className: 'tdt-anno'
    }).addTo(this.map)

    // 聚合：zoom < 12 时成簇，13 起展开成独立点位
    this.markerLayer = typeof L.markerClusterGroup === 'function'
      ? L.markerClusterGroup({
          disableClusteringAtZoom: 13,
          maxClusterRadius: 60,
          showCoverageOnHover: false,
          spiderfyOnMaxZoom: true,
          chunkedLoading: true
        })
      : L.layerGroup()
    this.map.addLayer(this.markerLayer)

    // 侧边栏收起/展开会改变容器宽度，Leaflet 自己感知不到，必须主动 invalidateSize
    if (typeof ResizeObserver !== 'undefined') {
      this.resizeObserver = new ResizeObserver(() => this.map?.invalidateSize())
      this.resizeObserver.observe(container)
    }

    return this.map
  }

  /**
   * @param {Array<{id:any, name:string, lng:number, lat:number, state:string, extra?:object}>} devices
   */
  setDevices(devices) {
    if (!this.map) {
      return
    }
    this.markerLayer.clearLayers()
    this.markers.clear()
    this.devices = devices || []

    for (const device of this.devices) {
      const marker = L.marker([device.lat, device.lng], {
        icon: buildIcon(device.state, device.name),
        title: device.name,
        riseOnHover: true
      })
      marker.bindPopup(buildPopup(device), {
        closeButton: false,
        offset: [0, -30],
        className: 'iot-popup',
        minWidth: 190
      })
      marker.on('click', () => {
        if (typeof this.onMarkerClick === 'function') {
          this.onMarkerClick(device)
        }
      })
      this.markers.set(String(device.id), marker)
      this.markerLayer.addLayer(marker)
    }
  }

  updateState(id, state) {
    const marker = this.markers.get(String(id))
    if (!marker) {
      return
    }
    const device = this.devices.find((d) => String(d.id) === String(id))
    if (!device) {
      return
    }
    device.state = state
    marker.setIcon(buildIcon(state, device.name))
    marker.setPopupContent(buildPopup(device))
  }

  focus(id, zoom = 15) {
    const marker = this.markers.get(String(id))
    if (!marker || !this.map) {
      return
    }
    this.map.setView(marker.getLatLng(), Math.max(zoom, this.map.getZoom()))
    marker.openPopup()
  }

  fitDevices() {
    if (!this.map || this.markers.size === 0) {
      return
    }
    const bounds = L.latLngBounds([...this.markers.values()].map((m) => m.getLatLng()))
    this.map.fitBounds(bounds, { padding: [50, 50], maxZoom: 14 })
  }

  resize() {
    this.map?.invalidateSize()
  }

  destroy() {
    this.resizeObserver?.disconnect()
    this.resizeObserver = null
    this.markers.clear()
    this.devices = []
    this.map?.remove()
    this.map = null
  }
}

/* ---------------- 图标与气泡 ---------------- */

/**
 * 自绘 SVG 图标而不是用默认 marker：
 * 默认蓝色水滴无法表达三态，换图又得准备 3 张 png（还要处理 2x 屏）。
 * 内联 SVG 只有几百字节，颜色由状态决定，hover 时还能用 CSS 放大。
 */
function buildIcon(state, name) {
  const color = COLORS[state] || COLORS[DeviceState.OFFLINE]
  const alarm = state === DeviceState.ALARM

  return L.divIcon({
    className: 'iot-marker',
    iconSize: [26, 34],
    iconAnchor: [13, 34],
    popupAnchor: [0, -30],
    html: `
      <span class="pin${alarm ? ' pin-alarm' : ''}" style="--pin:${color}">
        ${alarm ? '<i class="halo"></i>' : ''}
        <svg viewBox="0 0 26 34" width="26" height="34" aria-hidden="true">
          <path d="M13 1C6.9 1 2 5.9 2 12c0 8.3 11 21 11 21s11-12.7 11-21c0-6.1-4.9-11-11-11z"
                fill="${color}" stroke="#fff" stroke-width="1.6" />
          <circle cx="13" cy="12" r="4.4" fill="#fff" />
        </svg>
      </span>
      <em class="pin-name">${escapeHtml(name)}</em>
    `
  })
}

function buildPopup(device) {
  const state = device.state || DeviceState.OFFLINE
  const extra = device.extra || {}
  const rows = Object.entries(extra)
    .map(([k, v]) => `<div class="row"><span>${escapeHtml(k)}</span><b>${escapeHtml(String(v))}</b></div>`)
    .join('')

  return `
    <div class="iot-pop-body">
      <div class="pop-head">
        <strong>${escapeHtml(device.name)}</strong>
        <span class="badge" style="--pin:${COLORS[state]}">${LABELS[state] || state}</span>
      </div>
      ${rows}
      <div class="row muted"><span>坐标</span><b class="num">${device.lng.toFixed(6)}, ${device.lat.toFixed(6)}</b></div>
    </div>
  `
}

function escapeHtml(text) {
  return String(text ?? '').replace(/[&<>"']/g, (c) => ({
    '&': '&amp;',
    '<': '&lt;',
    '>': '&gt;',
    '"': '&quot;',
    "'": '&#39;'
  }[c]))
}
