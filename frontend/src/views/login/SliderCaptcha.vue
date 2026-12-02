<template>
  <div class="slider-cap">
    <!-- 画布：背景图自带缺口，拼图块跟随拖动 -->
    <div
      class="canvas"
      :class="{ shake }"
      :style="{ width: canvasW + 'px', height: canvasH + 'px' }"
    >
      <img
        v-if="captcha"
        class="bg"
        :src="captcha.backgroundImage"
        alt="验证码背景"
        draggable="false"
      />
      <img
        v-if="captcha"
        class="piece"
        :src="captcha.pieceImage"
        alt="拼图块"
        draggable="false"
        :style="pieceStyle"
      />

      <div v-if="loading" class="mask">
        <el-icon class="is-loading spin"><Loading /></el-icon>
      </div>

      <button class="refresh" type="button" title="换一张" @click="reload">
        <el-icon><Refresh /></el-icon>
      </button>
    </div>

    <!-- 滑轨 -->
    <div class="track" :class="status" :style="{ width: canvasW + 'px' }">
      <div class="fill" :style="{ width: fillWidth + 'px' }" />
      <span class="hint">{{ hintText }}</span>
      <div
        class="handle"
        :style="{ transform: `translateX(${dragX}px)` }"
        @pointerdown="onPointerDown"
      >
        <el-icon>
          <component :is="status === 'success' ? 'Check' : 'DArrowRight'" />
        </el-icon>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { fetchCaptcha, verifyCaptcha } from '@/api/auth'

/**
 * 滑块拼图验证码。
 *
 * <h3>与后端约定的几何参数（改一边必须改另一边）</h3>
 * 画布 320×120、拼图块 52×52、**纵向固定 y=24**、只做水平拖动。
 * 提交的 x 是拼图块左边缘相对画布左侧的像素值，服务端容差 6px。
 * 这三个数字来自 CaptchaService 的常量，不对齐就会出现「怎么拖都验不过」。
 *
 * <h3>为什么用 pointer 事件而不是 mouse</h3>
 * pointerdown/move/up 一套代码同时支持鼠标、触摸屏和触控笔，
 * 答辩现场用投影笔或触摸屏演示时不会失灵。
 *
 * <h3>时间戳为什么要传</h3>
 * 服务端可以用 duration 识别「30ms 拖完 200px」这类机器行为。
 * 这一版服务端只记录不判定，但字段先留着，后续加风控不用改协议。
 */
const emit = defineEmits(['success', 'reset'])

const HANDLE_W = 52
const PIECE_Y = 24

const captcha = ref(null)
const loading = ref(false)
const shake = ref(false)
const dragX = ref(0)

/** idle | dragging | verifying | success | fail */
const status = ref('idle')

const geo = reactive({ canvasW: 320, canvasH: 120, pieceW: HANDLE_W, pieceH: HANDLE_W })

const canvasW = computed(() => geo.canvasW)
const canvasH = computed(() => geo.canvasH)
const maxDrag = computed(() => Math.max(0, geo.canvasW - geo.pieceW))
const fillWidth = computed(() => dragX.value + geo.pieceW)

const pieceStyle = computed(() => ({
  width: `${geo.pieceW}px`,
  height: `${geo.pieceH}px`,
  top: `${PIECE_Y}px`,
  left: `${dragX.value}px`
}))

const hintText = computed(() => {
  switch (status.value) {
    case 'success':
      return '验证通过'
    case 'verifying':
      return '校验中…'
    case 'fail':
      return '未对齐，请再试一次'
    default:
      return '按住滑块，拖动完成拼图'
  }
})

/* ---------------- 取图 ---------------- */

async function load() {
  loading.value = true
  status.value = 'idle'
  dragX.value = 0
  try {
    const data = await fetchCaptcha()
    captcha.value = data
    geo.canvasW = data.canvasWidth
    geo.canvasH = data.canvasHeight
    geo.pieceW = data.pieceWidth
    geo.pieceH = data.pieceHeight
  } catch (e) {
    ElMessage.error(e.message || '验证码加载失败')
  } finally {
    loading.value = false
  }
}

function reload() {
  if (loading.value || status.value === 'verifying') {
    return
  }
  emit('reset')
  load()
}

/* ---------------- 拖动 ---------------- */

let startClientX = 0
let baseDragX = 0
let startAt = 0
let moving = false

function onPointerDown(event) {
  if (!captcha.value || loading.value || status.value === 'success' || status.value === 'verifying') {
    return
  }
  moving = true
  status.value = 'dragging'
  startClientX = event.clientX
  baseDragX = dragX.value
  startAt = Date.now()
  event.currentTarget.setPointerCapture?.(event.pointerId)

  window.addEventListener('pointermove', onPointerMove)
  window.addEventListener('pointerup', onPointerUp)
  window.addEventListener('pointercancel', onPointerUp)
}

function onPointerMove(event) {
  if (!moving) {
    return
  }
  const next = baseDragX + (event.clientX - startClientX)
  dragX.value = Math.min(Math.max(next, 0), maxDrag.value)
}

function onPointerUp() {
  if (!moving) {
    return
  }
  moving = false
  window.removeEventListener('pointermove', onPointerMove)
  window.removeEventListener('pointerup', onPointerUp)
  window.removeEventListener('pointercancel', onPointerUp)

  // 几乎没拖动就松手，当成误触，不算一次校验（避免白白消耗验证码）
  if (dragX.value < 4) {
    dragX.value = 0
    status.value = 'idle'
    return
  }
  submit()
}

async function submit() {
  const duration = Date.now() - startAt
  status.value = 'verifying'
  try {
    const data = await verifyCaptcha({
      captchaId: captcha.value.captchaId,
      x: Math.round(dragX.value),
      duration
    })
    status.value = 'success'
    emit('success', data.ticket)
  } catch (e) {
    status.value = 'fail'
    shake.value = true
    ElMessage.warning(e.message || '验证未通过')
    emit('reset')
    // 失败必须换一张：同一张图的答案已经被试过了，继续试等于给暴力破解送机会
    setTimeout(() => {
      shake.value = false
      load()
    }, 700)
  }
}

/**
 * 供父组件调用：
 * 登录失败、或后端提示「滑块已失效」时，重置验证码并清掉旧 ticket。
 */
function reset() {
  emit('reset')
  dragX.value = 0
  status.value = 'idle'
  load()
}

defineExpose({ reset })

onMounted(load)
onBeforeUnmount(() => {
  window.removeEventListener('pointermove', onPointerMove)
  window.removeEventListener('pointerup', onPointerUp)
  window.removeEventListener('pointercancel', onPointerUp)
})
</script>

<style scoped>
.slider-cap {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.canvas {
  position: relative;
  border-radius: 8px;
  overflow: hidden;
  background: #eef2f8;
  box-shadow: inset 0 0 0 1px var(--line);
  user-select: none;
  touch-action: none;
}

.bg {
  width: 100%;
  height: 100%;
  display: block;
  object-fit: cover;
  pointer-events: none;
}

.piece {
  position: absolute;
  border-radius: 4px;
  filter: drop-shadow(0 3px 6px rgba(0, 0, 0, 0.28));
  pointer-events: none;
  will-change: left;
}

.spin {
  font-size: 22px;
  color: var(--brand-600);
}

.mask {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  background: rgba(244, 246, 251, 0.72);
  backdrop-filter: blur(1px);
}

.refresh {
  position: absolute;
  top: 8px;
  right: 8px;
  width: 28px;
  height: 28px;
  display: grid;
  place-items: center;
  border: 0;
  border-radius: 50%;
  color: #fff;
  background: rgba(11, 26, 51, 0.45);
  cursor: pointer;
  backdrop-filter: blur(2px);
}

.refresh:hover {
  background: rgba(11, 26, 51, 0.7);
}

/* ---------- 滑轨 ---------- */

.track {
  position: relative;
  height: 42px;
  border-radius: 8px;
  background: #f1f4fa;
  border: 1px solid var(--line);
  overflow: hidden;
  user-select: none;
}

.fill {
  position: absolute;
  inset: 0 auto 0 0;
  background: linear-gradient(90deg, rgba(30, 94, 255, 0.18), rgba(30, 94, 255, 0.06));
  transition: width 0.24s ease;
}

.track.success .fill {
  background: linear-gradient(90deg, rgba(18, 183, 106, 0.24), rgba(18, 183, 106, 0.08));
}

.track.fail .fill {
  background: linear-gradient(90deg, rgba(240, 68, 56, 0.2), rgba(240, 68, 56, 0.06));
}

.hint {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  font-size: 12.5px;
  color: var(--ink-500);
  letter-spacing: 0.3px;
  pointer-events: none;
  transition: opacity 0.2s ease;
}

.track.success .hint {
  color: #087443;
  font-weight: 600;
}

.track.fail .hint {
  color: #b42318;
}

.handle {
  position: absolute;
  top: 0;
  left: 0;
  width: 52px;
  height: 100%;
  display: grid;
  place-items: center;
  border-radius: 7px;
  color: #fff;
  background: linear-gradient(135deg, #3b7bff, #1e5eff);
  box-shadow: 0 2px 10px rgba(30, 94, 255, 0.35);
  cursor: grab;
  touch-action: none;
  transition: background 0.2s ease;
}

.track.dragging .handle,
.track.verifying .handle {
  cursor: grabbing;
  transition: none;
}

.track.success .handle {
  background: linear-gradient(135deg, #2ed47a, #12b76a);
  box-shadow: 0 2px 10px rgba(18, 183, 106, 0.35);
  cursor: default;
}

.track.fail .handle {
  background: linear-gradient(135deg, #ff8a7d, #f04438);
  box-shadow: 0 2px 10px rgba(240, 68, 56, 0.3);
}

/* 抖动：失败时给出身体能感知的反馈，而不只是一行文字 */
.shake {
  animation: shake 0.42s cubic-bezier(0.36, 0.07, 0.19, 0.97);
}

@keyframes shake {
  10%,
  90% {
    transform: translateX(-2px);
  }
  20%,
  80% {
    transform: translateX(3px);
  }
  30%,
  50%,
  70% {
    transform: translateX(-5px);
  }
  40%,
  60% {
    transform: translateX(5px);
  }
}
</style>
