/**
 * 认证相关接口。
 *
 * <p>路径都以 /api/v1 开头，与后端、网关白名单保持一致。
 * 全部走网关（9000），不直连认证服务（8081）。
 */
import request from './request'

/** 取一张滑块验证码 */
export function fetchCaptcha() {
  return request({ url: '/api/v1/auth/captcha', method: 'get' })
}

/**
 * 校验滑块落点。
 *
 * @param {{captchaId: string, x: number, duration: number}} payload
 */
export function verifyCaptcha(payload) {
  return request({ url: '/api/v1/auth/captcha/verify', method: 'post', data: payload })
}

/** 取 SM2 公钥（每次服务重启都会变，必须实时拉取，不能硬编码） */
export function fetchPublicKey() {
  return request({ url: '/api/v1/auth/public-key', method: 'get' })
}

/**
 * 登录。password 必须是 SM2 密文，不是明文。
 */
export function login(payload) {
  return request({ url: '/api/v1/auth/login', method: 'post', data: payload })
}

/** 当前登录用户信息（刷新页面后恢复会话） */
export function fetchProfile() {
  return request({ url: '/api/v1/auth/me', method: 'get' })
}

/** 退出登录 */
export function logout() {
  return request({ url: '/api/v1/auth/logout', method: 'post' })
}

/**
 * 用户列表（仅 ADMIN）。
 *
 * <p>响应不含 password / salt / phone，后端 UserVO 已把敏感列裁掉。
 */
export function fetchUsers() {
  return request({ url: '/api/v1/auth/users', method: 'get' })
}

/**
 * 新增用户（仅 ADMIN）。
 *
 * <p>password 必须先取 /api/v1/auth/public-key 的公钥用 SM2 加密，
 * 与登录保持同一条加密链路；角色不传时后端默认 OPERATOR。
 *
 * @param {{username:string,password:string,realName:string,deptName?:string,roleCode?:string}} payload
 */
export function createUser(payload) {
  return request({ url: '/api/v1/auth/users', method: 'post', data: payload })
}
