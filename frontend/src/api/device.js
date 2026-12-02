/**
 * 设备管理接口。
 *
 * <p>全部走网关；路径与后端 `DeviceController` / `DeviceMetaController` 一一对应。
 */
import request from './request'

/* ---------------- 设备台账 ---------------- */

/**
 * 分页查询。
 *
 * @param {object} params pageNum / pageSize / keyword / typeId / groupId / includeSubGroup /
 *                        status / armStatus / calibrateFlag
 */
export function fetchDevicePage(params) {
  return request({ url: '/api/v1/devices', method: 'get', params })
}

/** 首页 8 个统计卡 */
export function fetchDeviceStats() {
  return request({ url: '/api/v1/devices/stats', method: 'get' })
}

export function fetchDevice(id) {
  return request({ url: `/api/v1/devices/${id}`, method: 'get' })
}

export function createDevice(data) {
  return request({ url: '/api/v1/devices', method: 'post', data })
}

export function updateDevice(id, data) {
  return request({ url: `/api/v1/devices/${id}`, method: 'put', data })
}

export function deleteDevice(id) {
  return request({ url: `/api/v1/devices/${id}`, method: 'delete' })
}

/** 批量删除（后端要求 ADMIN 角色） */
export function batchDeleteDevices(ids) {
  return request({ url: '/api/v1/devices/batch-delete', method: 'post', data: { ids } })
}

/** 设备替换：换物理表但保留历史数据 */
export function replaceDevice(id, data) {
  return request({ url: `/api/v1/devices/${id}/replace`, method: 'post', data })
}

/**
 * 导出 CSV。
 *
 * <p>用 blob 下载而不是直接 window.open：后者无法带上 Authorization 头，
 * 会被网关 401 拦掉。这里用 axios 走正常的请求拦截器，拿到二进制再触发下载。
 */
export async function exportDevices(params) {
  const blob = await request({
    url: '/api/v1/devices/export',
    method: 'get',
    params,
    responseType: 'blob'
  })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `设备台账-${new Date().toISOString().slice(0, 10)}.csv`
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  // 释放内存：不 revoke 的话大文件会一直占着
  URL.revokeObjectURL(url)
}

/* ---------------- 字典 ---------------- */

export function fetchDeviceTypes() {
  return request({ url: '/api/v1/device-types', method: 'get' })
}

export function createDeviceType(data) {
  return request({ url: '/api/v1/device-types', method: 'post', data })
}

export function updateDeviceType(id, data) {
  return request({ url: `/api/v1/device-types/${id}`, method: 'put', data })
}

export function deleteDeviceType(id) {
  return request({ url: `/api/v1/device-types/${id}`, method: 'delete' })
}

/**
 * 分组树。
 *
 * @param {number} groupType 1 行业 / 2 区域
 */
export function fetchGroupTree(groupType) {
  return request({ url: '/api/v1/device-groups/tree', method: 'get', params: { groupType } })
}

export function createGroup(data) {
  return request({ url: '/api/v1/device-groups', method: 'post', data })
}

export function updateGroup(id, data) {
  return request({ url: `/api/v1/device-groups/${id}`, method: 'put', data })
}

export function deleteGroup(id) {
  return request({ url: `/api/v1/device-groups/${id}`, method: 'delete' })
}

export function fetchVendors() {
  return request({ url: '/api/v1/vendors', method: 'get' })
}

/** 地图点位 */
export function fetchMapPoints(params) {
  return request({ url: '/api/v1/devices/map', method: 'get', params })
}
