<template>
  <header class="head">
    <div class="left">
      <el-icon class="hamburger" @click="$emit('toggle')">
        <component :is="collapsed ? 'Expand' : 'Fold'" />
      </el-icon>
      <div class="crumb">
        <span class="root">城市运行管理中心</span>
        <el-icon class="sep"><ArrowRight /></el-icon>
        <strong>{{ currentTitle }}</strong>
      </div>
    </div>

    <div class="right">
      <!-- 演示时把后端连通状态摆在顶栏，答辩现场一眼能看出服务是否在跑 -->
      <div class="status" :class="online ? 'ok' : 'bad'">
        <i class="pulse" />
        <span>{{ online ? '服务正常' : '服务异常' }}</span>
      </div>

      <el-dropdown trigger="click" @command="onCommand">
        <div class="user">
          <div class="avatar">{{ initial }}</div>
          <div class="meta">
            <strong>{{ user.displayName }}</strong>
            <span>{{ user.deptName || '—' }}</span>
          </div>
          <el-icon class="caret"><ArrowDown /></el-icon>
        </div>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item disabled>
              账号：{{ user.profile?.username || '—' }}
            </el-dropdown-item>
            <el-dropdown-item disabled>
              角色：{{ user.roles.join('、') || '—' }}
            </el-dropdown-item>
            <el-dropdown-item v-if="user.isAdmin" divided command="add-user">新增用户</el-dropdown-item>
            <el-dropdown-item :divided="!user.isAdmin" command="logout">退出登录</el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
    </div>
  </header>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '@/stores/user'

defineProps({
  collapsed: { type: Boolean, default: false }
})
defineEmits(['toggle'])

const route = useRoute()
const router = useRouter()
const user = useUserStore()

const currentTitle = computed(() => route.meta?.title || '监测概览')
const initial = computed(() => (user.displayName || 'U').slice(0, 1))

/* ---------- 连通性探测 ---------- */

const online = ref(true)
let timer = null

/**
 * 用最轻的接口探活（公钥接口在白名单里，不需要 token，也不会写库）。
 * 只改本地状态，不弹窗——网络抖动频繁弹提示比不提示更烦人。
 */
async function ping() {
  try {
    const resp = await fetch('/api/v1/auth/public-key', { method: 'GET' })
    online.value = resp.ok
  } catch (e) {
    online.value = false
  }
}

onMounted(() => {
  ping()
  timer = setInterval(ping, 30000)
})

onBeforeUnmount(() => {
  if (timer) {
    clearInterval(timer)
  }
})

/* ---------- 用户操作 ---------- */

async function onCommand(command) {
  // 顶栏直接跳用户管理并带上 create=1，页面挂载后自动打开新增弹窗，
  // 省掉「先找到菜单 → 再点新增」两步
  if (command === 'add-user') {
    router.push('/users?create=1')
    return
  }
  if (command !== 'logout') {
    return
  }
  try {
    await ElMessageBox.confirm('确认退出登录？', '提示', {
      confirmButtonText: '退出',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch (e) {
    return
  }
  await user.logout()
  ElMessage.success('已退出登录')
  router.replace('/login')
}
</script>

<style scoped>
.head {
  height: 62px;
  flex: none;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 20px 0 14px;
  background: #fff;
  border-bottom: 1px solid var(--line);
}

.left {
  display: flex;
  align-items: center;
  gap: 12px;
}

.hamburger {
  font-size: 18px;
  color: var(--ink-500);
  cursor: pointer;
  padding: 6px;
  border-radius: 6px;
}

.hamburger:hover {
  background: var(--bg-page);
  color: var(--brand-600);
}

.crumb {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}

.crumb .root {
  color: var(--ink-500);
}

.crumb .sep {
  font-size: 10px;
  color: var(--ink-300);
}

.crumb strong {
  font-size: 14px;
  font-weight: 600;
  color: var(--ink-900);
}

.right {
  display: flex;
  align-items: center;
  gap: 18px;
}

.status {
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: 12.5px;
  padding: 5px 10px;
  border-radius: 20px;
}

.status.ok {
  color: #087443;
  background: #e9f9f1;
}

.status.bad {
  color: #b42318;
  background: #fef3f2;
}

.pulse {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: currentColor;
  box-shadow: 0 0 0 0 currentColor;
  animation: pulse 2.2s infinite;
}

@keyframes pulse {
  0% {
    box-shadow: 0 0 0 0 rgba(18, 183, 106, 0.45);
  }
  70% {
    box-shadow: 0 0 0 6px rgba(18, 183, 106, 0);
  }
  100% {
    box-shadow: 0 0 0 0 rgba(18, 183, 106, 0);
  }
}

.user {
  display: flex;
  align-items: center;
  gap: 9px;
  cursor: pointer;
  padding: 4px 6px;
  border-radius: 8px;
}

.user:hover {
  background: var(--bg-page);
}

.avatar {
  width: 32px;
  height: 32px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  font-size: 14px;
  font-weight: 600;
  color: #fff;
  background: linear-gradient(135deg, #2b6cff, #0f3f9e);
}

.meta {
  display: flex;
  flex-direction: column;
  line-height: 1.3;
}

.meta strong {
  font-size: 13px;
  color: var(--ink-900);
}

.meta span {
  font-size: 11px;
  color: var(--ink-500);
}

.caret {
  font-size: 12px;
  color: var(--ink-300);
}
</style>
