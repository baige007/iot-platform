<template>
  <div class="shell">
    <SideMenu :collapsed="collapsed" @toggle="collapsed = !collapsed" />
    <div class="main">
      <AppHeader :collapsed="collapsed" @toggle="collapsed = !collapsed" />
      <section class="content">
        <router-view v-slot="{ Component }">
          <transition name="fade" mode="out-in">
            <component :is="Component" />
          </transition>
        </router-view>
      </section>
    </div>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import SideMenu from './SideMenu.vue'
import AppHeader from './AppHeader.vue'

/**
 * 平台骨架：左侧固定菜单 + 顶部栏 + 内容区。
 *
 * <p>内容区单独滚动（而不是整页滚动）：设备列表、监测详情这类页面
 * 在数据多的时候需要固定在视口里滚动，顶栏和菜单不能跟着跑。
 */
const collapsed = ref(false)
</script>

<style scoped>
.shell {
  display: flex;
  height: 100%;
  background: var(--bg-page);
}

.main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  height: 100%;
}

.content {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 18px 20px 28px;
}

.fade-enter-active,
.fade-leave-active {
  transition: opacity 0.16s ease, transform 0.16s ease;
}

.fade-enter-from {
  opacity: 0;
  transform: translateY(6px);
}

.fade-leave-to {
  opacity: 0;
}
</style>
