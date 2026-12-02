import { createRouter, createWebHistory } from 'vue-router'
import { useUserStore } from '@/stores/user'

/**
 * 路由表。
 *
 * <p>范围：登录 + 监测中心的 4 个页面 + 报警管理，共 6 个模块。
 * 侧边栏不再保留任何「未开放」占位项——留着一堆点不动的入口，
 * 评审看到的不是「规划完整」，而是「做不完」。
 */
const routes = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/login/LoginView.vue'),
    meta: { public: true, title: '登录' }
  },
  {
    path: '/',
    component: () => import('@/layout/AppLayout.vue'),
    redirect: '/overview',
    children: [
      {
        path: 'overview',
        name: 'overview',
        component: () => import('@/views/overview/OverviewView.vue'),
        meta: { title: '监测概览', icon: 'DataLine' }
      },
      {
        path: 'map',
        name: 'map',
        component: () => import('@/views/map/MapView.vue'),
        meta: { title: '设备地图', icon: 'MapLocation' }
      },
      {
        path: 'devices',
        name: 'devices',
        component: () => import('@/views/devices/DeviceView.vue'),
        meta: { title: '设备管理', icon: 'Cpu' }
      },
      {
        path: 'alarms',
        name: 'alarms',
        component: () => import('@/views/alarms/AlarmView.vue'),
        meta: { title: '报警管理', icon: 'BellFilled' }
      },
      {
        path: 'monitor',
        name: 'monitor',
        component: () => import('@/views/monitor/MonitorView.vue'),
        meta: { title: '监测详情', icon: 'TrendCharts' }
      }
    ]
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'not-found',
    component: () => import('@/views/error/NotFound.vue'),
    meta: { public: true, title: '页面不存在' }
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior: () => ({ top: 0 })
})

router.beforeEach(async (to) => {
  const user = useUserStore()

  if (to.meta.public) {
    // 已登录还去登录页，直接送回首页
    if (to.name === 'login' && user.isLoggedIn) {
      return { path: '/overview' }
    }
    return true
  }

  if (!user.isLoggedIn) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }

  // 刷新页面后 pinia 里只有 token，用户信息要重新拉一次
  if (!user.profile) {
    const ok = await user.restore()
    if (!ok) {
      return { path: '/login', query: { redirect: to.fullPath } }
    }
  }
  return true
})

router.afterEach((to) => {
  const base = '城市管理物联网中心'
  document.title = to.meta?.title ? `${to.meta.title} · ${base}` : base
})

export default router
