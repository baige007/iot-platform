/**
 * 地图提供者抽象层。
 *
 * <h3>为什么要这一层</h3>
 * 底图供应商是「可替换的外部依赖」：天地图、高德、离线瓦片、内网 ArcGIS，
 * 换一次的影响面应该只有一个配置项，而不是散落在 5 个页面里的 200 行代码。
 * 页面只依赖这里定义的方法，具体实现（Leaflet / 高德 JS API / Mapbox）在 provider 里。
 *
 * <h3>答辩常见提问：为什么不用高德？</h3>
 * 这个抽象层本身就是答案——不是因为不看好高德，而是：
 * <ol>
 *   <li>设备 GPS 是 WGS84，天地图直接可用，高德需要 GCJ-02 纠偏，漏转就偏 300–500 米；</li>
 *   <li>政务场景要能说清数据来源（国家基础地理信息中心）；</li>
 *   <li>高德的 POI 检索、路径规划、实时路况在本项目里一个都用不到。</li>
 * </ol>
 * 保留接口意味着「评估过、能切换」，而不是「只会用某一个」。
 */

/** 设备点位状态，与后端 dev_device.status + 告警状态映射后的结果 */
export const DeviceState = {
  NORMAL: 'normal',
  ALARM: 'alarm',
  OFFLINE: 'offline'
}

/**
 * 地图提供者接口。
 *
 * <p>所有实现类都要覆盖这些方法；页面只调这些方法，不直接碰任何地图 SDK。
 */
export class MapProvider {
  /**
   * 初始化地图。
   * @param {HTMLElement} container 容器
   * @param {{center?: [number, number], zoom?: number}} [options]
   */
  init(container, options) {
    throw new Error('init 未实现')
  }

  /**
   * 批量设置设备点位（会清空旧点位）。
   * @param {Array<{id: number|string, name: string, lng: number, lat: number, state: string, extra?: object}>} devices
   */
  setDevices(devices) {
    throw new Error('setDevices 未实现')
  }

  /** 更新单个设备状态（报警/恢复时局部刷新，不重建全部点位） */
  updateState() {
    throw new Error('updateState 未实现')
  }

  /** 定位到某个设备 */
  focus() {
    throw new Error('focus 未实现')
  }

  /** 视野包含所有设备 */
  fitDevices() {
    throw new Error('fitDevices 未实现')
  }

  /** 调整尺寸（侧边栏收起/展开后必须调用，否则瓦片错位） */
  resize() {}

  /** 销毁，释放事件与 DOM */
  destroy() {}
}

/**
 * 创建地图提供者。
 *
 * @param {'tianditu'} type 实现类型，后续可扩展 'amap' / 'offline'
 * @returns {import('./TiandituProvider.js').TiandituProvider}
 */
export async function createMapProvider(type = 'tianditu') {
  if (type === 'tianditu') {
    const { TiandituProvider } = await import('./TiandituProvider.js')
    return new TiandituProvider()
  }
  throw new Error(`未支持的地图提供者：${type}`)
}
