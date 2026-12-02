/**
 * 告警管理接口。
 *
 * <p>全部走网关，路径与后端 `AlarmController` 一一对应。
 * 注意告警没有删除接口——它是审计数据，只允许状态流转。
 */
import request from './request'

/**
 * 分页查询告警。
 *
 * @param {object} params pageNum / pageSize / level / status / onlyOpen /
 *                        deviceId / metricKey / keyword / startTime / endTime
 */
export function fetchAlarmPage(params) {
  return request({ url: '/api/v1/alarms', method: 'get', params })
}

/** 顶部统计卡 */
export function fetchAlarmStats() {
  return request({ url: '/api/v1/alarms/stats', method: 'get' })
}

export function fetchAlarm(id) {
  return request({ url: `/api/v1/alarms/${id}`, method: 'get' })
}

/** 确认：待处理 → 处置中 */
export function confirmAlarm(id) {
  return request({ url: `/api/v1/alarms/${id}/confirm`, method: 'post' })
}

/** 处置完成：→ 已处置，必须带说明 */
export function handleAlarm(id, remark) {
  return request({ url: `/api/v1/alarms/${id}/handle`, method: 'post', data: { remark } })
}

/** 标记误报：仅管理员 */
export function markAlarmFalse(id, remark) {
  return request({ url: `/api/v1/alarms/${id}/false-alarm`, method: 'post', data: { remark } })
}

/** 单条复原：已处置 / 误报 → 待处理，仅管理员 */
export function restoreAlarm(id) {
  return request({ url: `/api/v1/alarms/${id}/restore`, method: 'post' })
}

/**
 * 批量处理。
 *
 * <p>一次请求最多 200 条，服务端逐条执行并返回明细：
 * 已闭环的、不存在的、并发被抢先处理的都会单独标失败并给出原因，
 * 不会因为其中一条失败就整批回滚。
 *
 * @param {{action: 'confirm'|'handle'|'false-alarm'|'restore', ids: number[], remark?: string}} payload
 * @returns {{total:number, success:number, failed:number, items:Array<{id:number,success:boolean,message:string}>}}
 */
export function batchAlarms(payload) {
  return request({ url: '/api/v1/alarms/batch', method: 'post', data: payload })
}

/**
 * 告警趋势（按天或按小时）。
 *
 * @param {object} params days 回溯天数 / unit day|hour
 */
export function fetchAlarmTrend(params) {
  return request({ url: '/api/v1/alarms/trend', method: 'get', params })
}

/**
 * 高发设备排行。
 *
 * @param {object} params days 回溯天数 / limit 条数
 */
export function fetchTopDevices(params) {
  return request({ url: '/api/v1/alarms/top-devices', method: 'get', params })
}
