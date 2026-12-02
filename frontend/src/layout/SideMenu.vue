<template>
  <aside class="side" :class="{ collapsed }">
    <div class="brand">
      <div class="logo">
        <svg viewBox="0 0 32 32" width="22" height="22" aria-hidden="true">
          <path
            d="M16 3 5 9v14l11 6 11-6V9L16 3Z"
            fill="none"
            stroke="currentColor"
            stroke-width="1.8"
            stroke-linejoin="round"
          />
          <circle cx="16" cy="16" r="3.2" fill="currentColor" />
          <path d="M16 6v4M16 22v4M7.5 11l3.4 2M21.1 19l3.4 2M24.5 11l-3.4 2M10.9 19l-3.4 2"
                stroke="currentColor" stroke-width="1.4" stroke-linecap="round" />
        </svg>
      </div>
      <div v-show="!collapsed" class="brand-text">
        <strong>城市管理物联网</strong>
        <span>IoT Access Platform</span>
      </div>
    </div>

    <nav class="menu">
      <p v-show="!collapsed" class="group-title">监测中心</p>
      <router-link
        v-for="item in activeMenus"
        :key="item.path"
        :to="item.path"
        class="item"
        :title="collapsed ? item.title : ''"
      >
        <el-icon class="ico"><component :is="item.icon" /></el-icon>
        <span v-show="!collapsed" class="label">{{ item.title }}</span>
        <i v-show="!collapsed" class="dot" />
      </router-link>

      <p v-show="!collapsed" class="group-title">平台能力</p>
      <router-link
        v-for="item in opsMenus"
        :key="item.path"
        :to="item.path"
        class="item"
        :title="collapsed ? item.title : ''"
      >
        <el-icon class="ico"><component :is="item.icon" /></el-icon>
        <span v-show="!collapsed" class="label">{{ item.title }}</span>
        <!-- 未闭环数量直接挂在菜单上：报警管理这类页面，用户不进去也应该知道「有几条在等着」 -->
        <span v-if="!collapsed && alarmCount > 0" class="count">{{ alarmCount }}</span>
        <i v-else-if="!collapsed" class="dot" />
        <span v-else-if="alarmCount > 0" class="count mini">{{ alarmCount > 99 ? '99+' : alarmCount }}</span>
      </router-link>

      <!-- 系统管理只有 ADMIN 看得到。后端接口同样校验角色，
           这里隐藏菜单只是避免普通账号看到点不动的入口 -->
      <template v-if="user.isAdmin">
        <p v-show="!collapsed" class="group-title">系统管理</p>
        <router-link
          v-for="item in adminMenus"
          :key="item.path"
          :to="item.path"
          class="item"
          :title="collapsed ? item.title : ''"
        >
          <el-icon class="ico"><component :is="item.icon" /></el-icon>
          <span v-show="!collapsed" class="label">{{ item.title }}</span>
          <i v-show="!collapsed" class="dot" />
        </router-link>
      </template>
    </nav>

    <div class="side-foot">
      <el-tooltip :content="collapsed ? '展开菜单' : '收起菜单'" placement="right">
        <button class="collapse-btn" type="button" @click="$emit('toggle')">
          <el-icon><component :is="collapsed ? 'Expand' : 'Fold'" /></el-icon>
          <span v-show="!collapsed">收起</span>
        </button>
      </el-tooltip>
    </div>
  </aside>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { fetchAlarmStats } from '@/api/alarm'
import { useUserStore } from '@/stores/user'

defineProps({
  collapsed: { type: Boolean, default: false }
})
defineEmits(['toggle'])

const user = useUserStore()

/** 监测中心：只读设备与数据的 4 个页面 */
const activeMenus = [
  { path: '/overview', title: '监测概览', icon: 'DataLine' },
  { path: '/map', title: '设备地图', icon: 'MapLocation' },
  { path: '/devices', title: '设备管理', icon: 'Cpu' },
  { path: '/monitor', title: '监测详情', icon: 'TrendCharts' }
]

/**
 * 平台能力：需要「动手处置」的页面。
 *
 * <p>原来这里是 5 个标着「未开放」的按钮（报警管理 / 规则引擎 / 通知中心 /
 * 设备控制 / 统计分析）。现在只保留报警管理并做成真实模块，其余删除——
 * 理由是另外四个既无后台接口也无数据表：通知中心没有消息表、
 * 设备控制没有指令下发通道、统计分析与监测概览的「报警分析」重复、
 * 规则引擎已由 alarm_rule 的阈值配置覆盖，单独立页会与告警详情互相打架。
 */
const opsMenus = [{ path: '/alarms', title: '报警管理', icon: 'BellFilled' }]

/** 系统管理：ADMIN 专属 */
const adminMenus = [{ path: '/users', title: '用户管理', icon: 'User' }]

const route = useRoute()
const alarmCount = ref(0)

async function refreshAlarmCount() {
  try {
    const s = await fetchAlarmStats()
    // 只算未闭环（待处理 + 处置中）：已处置和误报已经不需要人了
    alarmCount.value = (s.pending || 0) + (s.processing || 0)
  } catch (e) {
    // 取不到数字不影响导航，静默失败即可
  }
}

let timer = null

onMounted(() => {
  refreshAlarmCount()
  // 处置完告警回到别的页面，角标不该还停在旧数字上；60 秒一次足够，
  // 万一在报警页处置完，watch 会立刻补一次
  timer = setInterval(refreshAlarmCount, 60000)
})

onBeforeUnmount(() => {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
})

watch(() => route.fullPath, refreshAlarmCount)
</script>

<style scoped>
.side {
  width: 224px;
  flex: 0 0 224px;
  height: 100%;
  display: flex;
  flex-direction: column;
  background: linear-gradient(180deg, #0d2140 0%, #0a1a33 100%);
  color: #cfdaf0;
  transition: width 0.2s ease, flex-basis 0.2s ease;
  border-right: 1px solid rgba(255, 255, 255, 0.06);
}

.side.collapsed {
  width: 68px;
  flex-basis: 68px;
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 62px;
  padding: 0 16px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
}

.logo {
  width: 34px;
  height: 34px;
  border-radius: 9px;
  display: grid;
  place-items: center;
  color: #7fd4ff;
  background: radial-gradient(circle at 30% 25%, #1b4c8f, #102c54);
  box-shadow: inset 0 0 0 1px rgba(127, 212, 255, 0.25);
  flex: none;
}

.brand-text {
  display: flex;
  flex-direction: column;
  line-height: 1.25;
  overflow: hidden;
  white-space: nowrap;
}

.brand-text strong {
  font-size: 14px;
  color: #eaf2ff;
  letter-spacing: 0.5px;
}

.brand-text span {
  font-size: 10px;
  color: #6f86ab;
  letter-spacing: 0.6px;
  text-transform: uppercase;
}

.menu {
  flex: 1;
  overflow-y: auto;
  padding: 12px 10px 4px;
}

.group-title {
  margin: 14px 8px 8px;
  font-size: 11px;
  letter-spacing: 1.2px;
  color: #5f7794;
}

.item {
  position: relative;
  width: 100%;
  display: flex;
  align-items: center;
  gap: 10px;
  height: 40px;
  padding: 0 12px;
  margin-bottom: 4px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: #b9c8e2;
  font-size: 13.5px;
  cursor: pointer;
  transition: background 0.16s ease, color 0.16s ease;
  text-align: left;
}

.item:hover {
  background: rgba(255, 255, 255, 0.06);
  color: #eaf2ff;
}

/* 当前菜单：左侧高亮条 + 渐变底，比整块高亮更克制 */
.item.router-link-active {
  background: linear-gradient(90deg, rgba(30, 94, 255, 0.32), rgba(30, 94, 255, 0.06));
  color: #ffffff;
}

.item.router-link-active::before {
  content: '';
  position: absolute;
  left: 0;
  top: 8px;
  bottom: 8px;
  width: 3px;
  border-radius: 0 3px 3px 0;
  background: #4d8bff;
}

.ico {
  font-size: 17px;
  flex: none;
}

.label {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: transparent;
}

.item.router-link-active .dot {
  background: #7fd4ff;
  box-shadow: 0 0 8px #7fd4ff;
}

/* 未闭环告警数：红色实心角标，比灰底「未开放」标签更能推动人去点 */
.count {
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 9px;
  background: #f04438;
  color: #fff;
  font-size: 11px;
  font-weight: 600;
  line-height: 18px;
  text-align: center;
  flex: none;
}

/* 收起态没有文字，角标浮到图标右上角，才不至于把 68px 的宽度撑开 */
.count.mini {
  position: absolute;
  top: 3px;
  right: 3px;
  min-width: 15px;
  height: 15px;
  padding: 0 3px;
  line-height: 15px;
  font-size: 10px;
}

.side-foot {
  padding: 10px;
  border-top: 1px solid rgba(255, 255, 255, 0.08);
}

.collapse-btn {
  width: 100%;
  height: 34px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  border-radius: 8px;
  background: transparent;
  color: #9fb2cf;
  font-size: 12px;
  cursor: pointer;
}

.collapse-btn:hover {
  color: #eaf2ff;
  border-color: rgba(127, 212, 255, 0.45);
}
</style>
