import axios from 'axios'
import { ElMessage } from 'element-plus'
import { getToken, removeToken } from '@/utils/token'

/**
 * axios 实例。
 *
 * <h3>两条约定，和后端一一对应</h3>
 * <ul>
 *   <li>业务失败返回 <b>HTTP 200</b>，失败信息在 body 的 {@code code} 里
 *       （后端刻意不把业务错误塞进 4xx，避免前端分不清「网关拦截」和「业务校验失败」）；</li>
 *   <li>只有网关鉴权失败才是真 401/503，body 里同样带 code。</li>
 * </ul>
 * 所以这里要同时处理 HTTP 层和业务层两套失败。
 */
const service = axios.create({
  // 留空表示同源。开发期由 Vite 把 /api 代理到网关 9000，
  // 生产由 Nginx 反代，前端代码不需要区分环境
  baseURL: import.meta.env.VITE_API_BASE || '',
  timeout: 15000,
  headers: { 'Content-Type': 'application/json' }
})

/** 避免 401 时并发请求弹出多个提示、跳转多次 */
let redirecting = false

function toLogin() {
  if (redirecting) {
    return
  }
  removeToken()

  // 已经在登录页时不要再整页跳转：登录失败本身可能返回 401，
  // 再 assign 一次会把用户已经拖好的滑块和输入清空，体验极差
  if (window.location.pathname.startsWith('/login')) {
    return
  }
  redirecting = true
  const current = window.location.pathname + window.location.search
  // 用整页跳转而不是 router.push：顺便把 pinia 里的用户态、
  // 页面内部的缓存全部清干净，避免残留半登录状态
  window.location.assign(`/login?redirect=${encodeURIComponent(current)}`)
}

service.interceptors.request.use(
  (config) => {
    const token = getToken()
    if (token) {
      config.headers.Authorization = `Bearer ${token}`
    }
    return config
  },
  (error) => Promise.reject(error)
)

service.interceptors.response.use(
  (response) => {
    const body = response.data
    // 文件流等非 R 结构直接返回
    if (!body || typeof body !== 'object' || !('code' in body)) {
      return body
    }
    if (body.code === 0) {
      return body.data
    }
    const err = new Error(body.message || '请求失败')
    err.code = body.code
    return Promise.reject(err)
  },
  (error) => {
    const status = error.response?.status
    const body = error.response?.data
    const code = body?.code

    if (status === 401) {
      // 区分「过期」与「失效」对用户没意义，都会跳登录；
      // 但提示文案要准确，否则用户会反复重试
      ElMessage.warning(body?.message || '登录已失效，请重新登录')
      toLogin()
      return Promise.reject(new Error(body?.message || '登录已失效'))
    }
    if (status === 503) {
      ElMessage.error(body?.message || '服务暂时不可用，请稍后重试')
      return Promise.reject(new Error(body?.message || '服务暂时不可用'))
    }
    if (status === 429) {
      ElMessage.warning('操作过于频繁，请稍后再试')
      return Promise.reject(new Error('请求过于频繁'))
    }

    const message = body?.message || error.message || '网络异常，请稍后重试'
    ElMessage.error(message)
    const err = new Error(message)
    err.code = code
    return Promise.reject(err)
  }
)

export default service
