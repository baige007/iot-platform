/**
 * 数据服务接口。
 *
 * <p>路径与后端 `TelemetryController` 一一对应，全部走网关。
 */
import request from './request'

/**
 * 接入自检：MQTT 是否连通、收到/入库/丢弃条数、今日入库行数。
 *
 * <p>概览页用它展示「链路是否还活着」，监测详情页不需要。
 */
export function fetchTelemetryStats() {
  return request({ url: '/api/v1/telemetry/stats', method: 'get' })
}

/**
 * 指标趋势。
 *
 * @param {object} params deviceId / metric / from / to / bucketSeconds
 *                        from / to 格式 yyyy-MM-dd HH:mm:ss；bucketSeconds 不传则由后端按跨度自动选
 */
export function fetchSeries(params) {
  return request({ url: '/api/v1/telemetry/series', method: 'get', params })
}

/**
 * 设备在线情况：本次在线时长与离线原因。
 */
export function fetchPresence(deviceId) {
  return request({ url: '/api/v1/telemetry/presence', method: 'get', params: { deviceId } })
}
