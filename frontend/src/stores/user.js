import { defineStore } from 'pinia'
import * as authApi from '@/api/auth'
import { getToken, setToken, removeToken } from '@/utils/token'

/**
 * 登录态。
 *
 * <p>token 存 localStorage（刷新页面不丢），用户信息存内存（刷新后由 {@link restore} 重新拉取）。
 * 为什么用户信息不一起存 localStorage：角色和权限是会被管理员改的，
 * 缓存在本地就可能出现「权限已经撤了，页面还能看到入口」的错觉。
 */
export const useUserStore = defineStore('user', {
  state: () => ({
    token: getToken(),
    profile: null,
    roles: [],
    permissions: []
  }),

  getters: {
    isLoggedIn: (state) => Boolean(state.token),
    displayName: (state) => state.profile?.realName || state.profile?.username || '未登录',
    deptName: (state) => state.profile?.deptName || '',
    isAdmin: (state) => state.roles.includes('ADMIN')
  },

  actions: {
    /**
     * 登录。
     *
     * @param {{username: string, password: string, captchaTicket: string}} payload
     *        password 需调用方先用 SM2 公钥加密
     */
    async login(payload) {
      const data = await authApi.login(payload)
      this.token = data.token
      setToken(data.token)
      this.roles = data.roles || []
      this.permissions = data.permissions || []
      this.profile = {
        userId: data.userId,
        username: data.username,
        realName: data.realName,
        deptName: data.deptName,
        avatar: data.avatar
      }
      return data
    },

    /**
     * 用已有 token 恢复会话（页面刷新时调用）。
     *
     * <p>失败不抛错：token 失效是常态（过期、被踢），
     * 交给路由守卫跳登录页即可，这里抛错会让页面加载中断。
     *
     * @returns {Promise<boolean>} 是否恢复成功
     */
    async restore() {
      if (!this.token) {
        return false
      }
      try {
        const data = await authApi.fetchProfile()
        this.profile = {
          userId: data.userId,
          username: data.username,
          realName: data.realName,
          deptName: data.deptName,
          avatar: data.avatar
        }
        this.roles = data.roles || []
        this.permissions = data.permissions || []
        return true
      } catch (e) {
        this.clear()
        return false
      }
    },

    async logout() {
      try {
        await authApi.logout()
      } catch (e) {
        // 退出接口失败也要清本地：否则用户会卡在「点退出没反应」的状态
      } finally {
        this.clear()
      }
    },

    clear() {
      this.token = ''
      this.profile = null
      this.roles = []
      this.permissions = []
      removeToken()
    },

    /** 权限判断，供按钮级控制使用 */
    hasPermission(code) {
      return this.permissions.includes(code)
    }
  }
})
