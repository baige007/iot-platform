/**
 * token 与登录态的本地存储。
 *
 * <p>单独抽一个文件而不是在 store 里直接写 localStorage：
 * axios 拦截器也要读 token，而 store 依赖 axios 封装的接口模块。
 * 两边都直接操作 localStorage 会形成循环依赖，这里做成无依赖的最底层。
 */

const TOKEN_KEY = 'iot_token'
const USERNAME_KEY = 'iot_remember_username'

export function getToken() {
  return localStorage.getItem(TOKEN_KEY) || ''
}

export function setToken(token) {
  localStorage.setItem(TOKEN_KEY, token)
}

export function removeToken() {
  localStorage.removeItem(TOKEN_KEY)
}

/** 记住用户名（不记口令：口令永远不落盘） */
export function getRememberedUsername() {
  return localStorage.getItem(USERNAME_KEY) || ''
}

export function setRememberedUsername(username) {
  if (username) {
    localStorage.setItem(USERNAME_KEY, username)
  } else {
    localStorage.removeItem(USERNAME_KEY)
  }
}
