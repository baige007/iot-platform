<template>
  <div class="login-page">
    <!--
      两层结构：
        第 1 层（底层）= 铺满整个视口的横向轨道，3 张照片与 3 条文案各占一屏、共用 index；
        第 2 层（上层）= 左侧品牌文案 + 右侧登录卡片，全部浮在底图之上。
      页面不再左右分栏，所以中间不存在任何竖向分割线。
    -->
    <div class="stage-bg" aria-hidden="true">
      <div class="bg-track" :style="trackStyle">
        <div v-for="(s, i) in slides" :key="s.title" class="bg-slide">
          <div class="bg-tone" :style="{ backgroundImage: s.tone }" />
          <div
            v-if="bgReady[i]"
            class="bg-photo"
            :style="{ backgroundImage: `url('${s.image}')` }"
          />
        </div>
      </div>
    </div>

    <!-- 装饰层也铺满全屏：网格 / 光晕 / 天际线不在半途被裁断 -->
    <div class="stage-decor" aria-hidden="true">
      <div class="grid-layer" />
      <div class="glow glow-a" />
      <div class="glow glow-b" />

      <!-- 城市天际线剪影：纯 SVG，不依赖任何图片资源，打包后也是几 KB -->
      <svg class="skyline" viewBox="0 0 900 220" preserveAspectRatio="none" aria-hidden="true">
        <g fill="rgba(125,180,255,0.10)">
          <rect x="20" y="120" width="54" height="100" />
          <rect x="86" y="88" width="38" height="132" />
          <rect x="136" y="140" width="64" height="80" />
          <rect x="212" y="62" width="46" height="158" />
          <rect x="270" y="108" width="72" height="112" />
          <rect x="354" y="80" width="40" height="140" />
          <rect x="406" y="132" width="58" height="88" />
          <rect x="476" y="46" width="52" height="174" />
          <rect x="540" y="96" width="66" height="124" />
          <rect x="618" y="124" width="44" height="96" />
          <rect x="674" y="70" width="56" height="150" />
          <rect x="742" y="112" width="62" height="108" />
          <rect x="816" y="88" width="46" height="132" />
        </g>
        <g fill="rgba(127,212,255,0.55)">
          <circle cx="109" cy="104" r="2.4" />
          <circle cx="235" cy="78" r="2.4" />
          <circle cx="502" cy="62" r="2.4" />
          <circle cx="700" cy="86" r="2.4" />
          <circle cx="838" cy="104" r="2.4" />
        </g>
        <g stroke="rgba(127,212,255,0.35)" stroke-width="1" fill="none">
          <path d="M109 104 L235 78 L502 62" />
          <path d="M502 62 L700 86 L838 104" />
        </g>
      </svg>
    </div>

    <!-- 连续渐变蒙层：全程平滑插值，没有硬边 -->
    <div class="bg-veil" aria-hidden="true" />

    <!-- 第 2 层：内容浮层（flex 子项，直接压在底层 absolute 图片之上） -->
    <section class="visual">
      <div class="visual-inner">
        <div class="mark">
          <svg viewBox="0 0 32 32" width="26" height="26" aria-hidden="true">
            <path
              d="M16 3 5 9v14l11 6 11-6V9L16 3Z"
              fill="none"
              stroke="currentColor"
              stroke-width="1.6"
              stroke-linejoin="round"
            />
            <circle cx="16" cy="16" r="3" fill="currentColor" />
            <path
              d="M16 6v4M16 22v4M7.6 11.2l3.2 1.9M21.2 18.9l3.2 1.9M24.4 11.2l-3.2 1.9M10.8 18.9l-3.2 1.9"
              stroke="currentColor"
              stroke-width="1.3"
              stroke-linecap="round"
            />
          </svg>
          <div class="mark-text">
            <strong>城市管理物联网中心</strong>
            <span>URBAN IOT OPERATION CENTER</span>
          </div>
        </div>

        <div class="slide-wrap" @mouseenter="paused = true" @mouseleave="paused = false">
          <!-- 文案轨道与底图轨道共用 index / 同一条 transition，所以是「一起划着换」 -->
          <div class="slide-viewport">
            <div class="slide-track" :style="trackStyle">
              <div v-for="(s, i) in slides" :key="s.title" class="slide">
                <p class="kicker">{{ s.kicker }}</p>
                <h2>{{ s.title }}</h2>
                <p class="desc">{{ s.desc }}</p>
              </div>
            </div>
          </div>

          <!-- 小导航栏：高亮跟着 index，当前条再按 progress 做 0→1 的进度填充 -->
          <div class="dots">
            <button
              v-for="(s, i) in slides"
              :key="s.title"
              type="button"
              class="dot"
              :class="{ on: i === index }"
              :aria-label="`第 ${i + 1} 张`"
              @click="goTo(i)"
            >
              <span class="dot-fill" :style="{ transform: `scaleX(${dotProgress(i)})` }" />
            </button>
          </div>
        </div>

        <!--
          这三个数按运行中 MySQL 的真实模拟数据取值（2026-12-01 快照），
          不再用与库里对不上的展示数：
            接入设备   = SELECT COUNT(*) FROM dev_device                     -> 10
            监测指标   = SELECT COUNT(DISTINCT metric_key) FROM ts_telemetry -> 15
            遥测数据点 = SELECT COUNT(*) FROM ts_telemetry                  -> 20,774
          登录页不在网关白名单里，拿不到需要 JWT 的 /api/v1/devices/stats，
          所以这里用静态快照；要改成实时值，需另加免鉴权的公开统计接口。
        -->
        <ul class="facts">
          <li>
            <strong class="num">10</strong>
            <span>接入设备</span>
          </li>
          <li>
            <strong class="num">15</strong>
            <span>监测指标</span>
          </li>
          <li>
            <strong class="num">20,774</strong>
            <span>遥测数据点</span>
          </li>
        </ul>
      </div>
    </section>

    <!-- 右侧登录浮层：卡片本身是半透明圆角层，压在底图之上 -->
    <section class="form-side">
      <div class="card">
        <header class="card-head">
          <h1>登 录</h1>
          <p>请使用平台分配的账号进入管理后台</p>
        </header>

        <el-form
          ref="formRef"
          :model="form"
          :rules="rules"
          label-position="top"
          size="large"
          @submit.prevent="submit"
        >
          <el-form-item prop="username">
            <el-input
              v-model="form.username"
              placeholder="请输入用户名"
              autocomplete="username"
              :prefix-icon="User"
              clearable
              @keyup.enter="focusNext"
            />
          </el-form-item>

          <el-form-item prop="password">
            <el-input
              ref="pwdRef"
              v-model="form.password"
              type="password"
              placeholder="请输入口令"
              autocomplete="current-password"
              :prefix-icon="Lock"
              show-password
              @keyup.enter="submit"
            />
          </el-form-item>

          <div class="captcha-block">
            <SliderCaptcha ref="captchaRef" @success="onCaptchaSuccess" @reset="onCaptchaReset" />
          </div>

          <div class="row">
            <el-checkbox v-model="remember">记住账号</el-checkbox>
            <span class="link" @click="onForget">忘记密码？</span>
          </div>

          <!--
            两个入口都绑 submit：回车走 form 的 submit，点击走 button 的 click。
            submit() 内部用同步置位的 submitting 做幂等，所以不会重复发请求。
          -->
          <el-button
            class="submit"
            type="primary"
            :loading="submitting"
            native-type="submit"
            @click="submit"
          >
            {{ submitting ? '登录中…' : '登 录' }}
          </el-button>
        </el-form>

        <footer class="card-foot">
          © 2026 城市运行管理中心 · 未经授权禁止访问
        </footer>
      </div>
    </section>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Lock, User } from '@element-plus/icons-vue'
import SliderCaptcha from './SliderCaptcha.vue'
import { fetchPublicKey } from '@/api/auth'
import { encrypt } from '@/utils/sm2'
import { useUserStore } from '@/stores/user'
import { getRememberedUsername, setRememberedUsername } from '@/utils/token'

const route = useRoute()
const router = useRouter()
const user = useUserStore()

const formRef = ref(null)
const pwdRef = ref(null)
const captchaRef = ref(null)

const form = reactive({
  username: getRememberedUsername(),
  password: ''
})
const remember = ref(Boolean(getRememberedUsername()))
const ticket = ref('')
const submitting = ref(false)

const rules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入口令', trigger: 'blur' }]
}

/* ---------------- 轮播 ---------------- */

/**
 * 本轮机制（按新需求重做，替换原先的交叉淡入 + 5.2s）：
 *
 *  1) 定时换张：每张停留 10s（DURATION），到点才切下一张，两张之间是静止的，
 *     不是连续不断的走马灯；
 *  2) 左右移动：底图和文案各是一条 300% 宽的 flex 轨道（每张 100% 宽，
 *     紧挨着排），共用 index 做 translateX(-index * 100%) 横移，0.8s 过渡。
 *     相邻两张在过渡期同时可见 —— 不会有黑背景、也不会有淡入淡出的空档；
 *  3) 文字一起划着换：文案轨道与底图轨道共用同一个 computed trackStyle，
 *     同一个 index、同一条 easing，所以文字是跟着照片一起横向滑过去的；
 *  4) 小导航栏同步：dots 共用 index 高亮；当前那条还按 progress 做 0→1 的
 *     进度填充。progress / 切换时机 / 悬停暂停全部由同一个计时器驱动，
 *     三者天然同步，不会出现「条走完了图还没换」的错位。
 *  5) 点 dot 可手动跳转并重置本张计时；鼠标悬停 .slide-wrap 时进度一起暂停。
 *
 * 照片在 frontend/public/login/（16:9、cover 铺满，规格见 README 第二十二节）。
 * 探测失败只渲染 tone 渐变兜底，不会白屏，也不影响轮播机制。
 */
const slides = [
  {
    kicker: '全域感知',
    title: '城市部件，一图统管',
    desc: '井盖、路灯、排水、燃气等 2 300 余个城市部件统一接入，按区域与行业分组管理。',
    image: '/login/login-bg-1.jpg',
    tone: 'linear-gradient(155deg, #08152b 0%, #0c2a52 48%, #123f74 100%)'
  },
  {
    kicker: '实时监测',
    title: '秒级上报，异常即告警',
    desc: '设备数据经 MQTT 接入，规则引擎实时判定阈值，告警在地图上直接定位。',
    image: '/login/login-bg-2.png',
    tone: 'linear-gradient(155deg, #061b2c 0%, #0b3a4a 48%, #12607a 100%)'
  },
  {
    kicker: '安全可信',
    title: '全链路国密保护',
    desc: '口令用 SM2 加密传输、SM3 校验摘要、SM4 保护敏感数据，密钥不落前端。',
    image: '/login/login-bg-3.jpg',
    tone: 'linear-gradient(155deg, #0a1230 0%, #1b2a5e 48%, #2b3f86 100%)'
  }
]

/** 每张停留时长（ms）；改这一个常量即可调整节奏 */
const DURATION = 10000
/** 计时刷新粒度：50ms / 20fps，用来填充 10s 的进度条，肉眼已完全顺滑 */
const TICK = 50

const index = ref(0)
/** 当前张已停留比例 0~1，驱动 dots 进度条 */
const progress = ref(0)
const paused = ref(false)
/** 三张照片是否加载成功；false 时只渲染渐变兜底层 */
const bgReady = ref(slides.map(() => false))

/** 底图轨道与文案轨道共用同一份 transform，天然同步 */
const trackStyle = computed(() => ({
  transform: `translateX(${-index.value * 100}%)`
}))

function dotProgress(i) {
  return i === index.value ? progress.value : 0
}

/** 手动跳转：换张并把本张计时归零，避免点完立刻被自动切走 */
function goTo(i) {
  if (i === index.value) {
    return
  }
  index.value = i
  progress.value = 0
  last = 0
}

let timer = null
let last = 0

/**
 * 单一时钟：同时驱动「进度条」「切换时机」「hover 暂停」，三者严格同源。
 * 计时用 Date.now() 的真实时间差，不用 rAF 帧时间戳 ——
 * 无头浏览器、后台标签页不产生渲染帧时，轮播照样能按 10s 换张。
 */
function tick() {
  const now = Date.now()
  if (!last) {
    last = now
  }
  // 标签页切后台再回来时 dt 会突然变大，限幅后不会一次性连跳好几张
  const dt = Math.min(now - last, 200)
  last = now

  if (!paused.value) {
    progress.value += dt / DURATION
    if (progress.value >= 1) {
      progress.value = 0
      index.value = (index.value + 1) % slides.length
    }
  }
}

onMounted(() => {
  /*
    预加载探测：没放照片时不渲染 .bg-photo。
    Vite 对 public 下不存在的文件会走 SPA fallback 返回 200 + text/html，
    若直接写进 background-image，浏览器会拿 HTML 当图片解码。
    这里用 Image 对象先探一次，只有真正解码成功才挂照片层。
  */
  slides.forEach((s, i) => {
    const probe = new Image()
    probe.onload = () => {
      bgReady.value[i] = true
    }
    probe.onerror = () => {
      bgReady.value[i] = false
    }
    probe.src = s.image
  })

  timer = setInterval(tick, TICK)
})

onBeforeUnmount(() => {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
})

/* ---------------- 表单 ---------------- */

function onCaptchaSuccess(t) {
  ticket.value = t
}

function onCaptchaReset() {
  ticket.value = ''
}

function focusNext() {
  pwdRef.value?.focus?.()
}

function onForget() {
  ElMessage.info('请联系系统管理员重置口令（本版本未开放自助找回）')
}

async function submit() {
  // 关键：submitting 必须在第一个 await 之前同步置位。
  // 回车会触发 form 的 submit、点击会触发 button 的 click，两个事件可能先后到达，
  // 如果等到校验（await）之后才置位，第二次调用会穿过守卫，导致连发两次登录请求
  if (submitting.value) {
    return
  }
  submitting.value = true

  try {
    const valid = await formRef.value?.validate().catch(() => false)
    if (!valid) {
      return
    }
    if (!ticket.value) {
      ElMessage.warning('请先完成滑块验证')
      return
    }

    // 每次登录都重新取公钥：服务重启会换密钥对，缓存的旧公钥必然解不开
    const keyResp = await fetchPublicKey()
    const cipher = encrypt(form.password, keyResp.publicKey)

    await user.login({
      username: form.username.trim(),
      password: cipher,
      captchaTicket: ticket.value
    })

    setRememberedUsername(remember.value ? form.username.trim() : '')

    ElMessage.success(`欢迎回来，${user.displayName}`)
    router.replace(safeRedirect(route.query.redirect))
  } catch (e) {
    ElMessage.error(e.message || '登录失败')
    // 失败后验证码已作废（服务端 ticket 一次性消费），必须换一张；
    // 口令也清掉——留着一个错的口令，用户容易反复点登录
    form.password = ''
    ticket.value = ''
    captchaRef.value?.reset()
  } finally {
    submitting.value = false
  }
}

/**
 * 只接受站内相对路径。
 *
 * <p>从 {@code ?redirect=} 直接跳转是典型的开放重定向入口：
 * 攻击者构造 {@code /login?redirect=https://evil.com} 就能在登录成功后把用户带走。
 * 这里只放行以单个 {@code /} 开头的路径。
 */
function safeRedirect(target) {
  if (typeof target !== 'string') {
    return '/overview'
  }
  return target.startsWith('/') && !target.startsWith('//') ? target : '/overview'
}
</script>

<style scoped>
/*
  .login-page 既是底层画布、也是上层 flex 容器：
  背景三层全部绝对定位（z-index 0 / 1 / 2），内容区是普通 flex 子项（z-index 3）。
  两者是「叠放」关系，而不是把页面切成左右两栏 —— 所以不会出现分割线。
*/
.login-page {
  position: relative;
  display: flex;
  align-items: center;
  min-height: 100vh;
  min-height: 100dvh;
  overflow: hidden;
  background: #08152b;
}

/* ---------------- 第 1 层：全屏横向轮播底图 ---------------- */

.stage-bg {
  position: absolute;
  inset: 0;
  z-index: 0;
  /* 轨道宽 300%，多出来的两张靠这里裁掉 */
  overflow: hidden;
  pointer-events: none;
}

/*
  横向轨道：3 个 .bg-slide 各占 100% 视口宽、紧挨着排列。
  translateX(-index * 100%) 一次正好平移一屏；过渡期前后两张同时可见，
  因此切换全程有画面，不会露出黑底、也不会有淡入淡出的空档。
*/
.bg-track,
.slide-track {
  display: flex;
  width: 100%;
  will-change: transform;
  transition: transform 0.8s cubic-bezier(0.65, 0.05, 0.36, 1);
}

.bg-track {
  position: absolute;
  inset: 0;
}

.bg-slide {
  position: relative;
  flex: 0 0 100%;
  height: 100%;
}

/*
  cover + 居中：图片等比缩放后铺满整个视口，多出来的部分被裁掉，
  永远不会拉伸变形、不会留白 —— 这就是「正好占满浏览器」。
*/
.bg-tone,
.bg-photo {
  position: absolute;
  inset: 0;
  background-size: cover;
  background-position: center;
  background-repeat: no-repeat;
}

/* 装饰层也铺满全屏，不在左右分栏处被裁断 */
.stage-decor {
  position: absolute;
  inset: 0;
  z-index: 1;
  overflow: hidden;
  pointer-events: none;
}

/*
  蒙层：连续线性插值，左深右浅，全程没有突变点。
  左侧压深保证品牌白字可读，右侧压浅让半透明卡片能透出底图。
*/
.bg-veil {
  position: absolute;
  inset: 0;
  z-index: 2;
  pointer-events: none;
  background-image: linear-gradient(
      90deg,
      rgba(6, 18, 40, 0.72) 0%,
      rgba(6, 18, 40, 0.52) 42%,
      rgba(6, 18, 40, 0.26) 100%
    ),
    linear-gradient(180deg, rgba(6, 18, 40, 0.24), rgba(6, 18, 40, 0.42));
}

/* ---------------- 左侧 ---------------- */

.visual {
  position: relative;
  z-index: 3;
  flex: 1 1 auto;
  min-width: 0;
  color: #e9f1ff;
  display: flex;
  align-items: center;
}

/* 装饰层统一压低，别把照片盖花；缺图时仍保留网格与天际线的氛围 */
.grid-layer {
  position: absolute;
  inset: 0;
  opacity: 0.5;
  background-image: linear-gradient(rgba(125, 180, 255, 0.07) 1px, transparent 1px),
    linear-gradient(90deg, rgba(125, 180, 255, 0.07) 1px, transparent 1px);
  background-size: 46px 46px;
  mask-image: radial-gradient(ellipse at 45% 45%, #000 35%, transparent 78%);
}

.glow {
  position: absolute;
  border-radius: 50%;
  filter: blur(70px);
  opacity: 0.32;
}

.glow-a {
  width: 420px;
  height: 420px;
  left: -80px;
  top: -60px;
  background: radial-gradient(circle, rgba(43, 108, 255, 0.75), transparent 65%);
}

.glow-b {
  width: 380px;
  height: 380px;
  right: -60px;
  bottom: 40px;
  background: radial-gradient(circle, rgba(53, 194, 255, 0.5), transparent 65%);
}

.skyline {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  width: 100%;
  height: 200px;
  opacity: 0.6;
  pointer-events: none;
}

.visual-inner {
  position: relative;
  z-index: 2;
  width: 100%;
  max-width: 620px;
  padding: 0 8% 40px;
}

.mark {
  display: flex;
  align-items: center;
  gap: 12px;
  color: #7fd4ff;
  margin-bottom: 56px;
}

.mark-text {
  display: flex;
  flex-direction: column;
  line-height: 1.35;
}

.mark-text strong {
  font-size: 16px;
  color: #f2f7ff;
  letter-spacing: 1.5px;
}

.mark-text span {
  font-size: 10px;
  letter-spacing: 2.4px;
  color: #6f8cb6;
}

.slide-wrap {
  min-height: 186px;
}

/* 文案轨道视口：只露当前一屏，其余两张被裁在右侧，横移时依次滑入 */
.slide-viewport {
  overflow: hidden;
}

.slide {
  flex: 0 0 100%;
  min-width: 0;
}

.kicker {
  display: inline-block;
  margin: 0 0 14px;
  padding: 3px 10px;
  font-size: 11.5px;
  letter-spacing: 2px;
  color: #8fd0ff;
  border: 1px solid rgba(143, 208, 255, 0.35);
  border-radius: 4px;
}

.slide h2 {
  margin: 0 0 14px;
  font-size: 34px;
  line-height: 1.28;
  font-weight: 600;
  letter-spacing: 1px;
  color: #ffffff;
}

.desc {
  margin: 0;
  max-width: 480px;
  font-size: 14px;
  line-height: 1.95;
  color: #a9c0e0;
}

.dots {
  display: flex;
  gap: 8px;
  margin-top: 26px;
}

/* 小导航栏：当前条拉长，内部 .dot-fill 由 rAF 的 progress 做 0→1 填充 */
.dot {
  position: relative;
  width: 22px;
  height: 3px;
  border: 0;
  border-radius: 3px;
  background: rgba(255, 255, 255, 0.22);
  cursor: pointer;
  overflow: hidden;
  transition: width 0.24s ease, background 0.24s ease;
}

.dot.on {
  width: 40px;
  background: rgba(127, 212, 255, 0.28);
}

.dot-fill {
  position: absolute;
  inset: 0;
  background: #7fd4ff;
  transform-origin: left center;
  will-change: transform;
}

.facts {
  display: flex;
  gap: 46px;
  margin: 46px 0 0;
  padding: 0;
  list-style: none;
}

.facts li {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.facts strong {
  font-size: 22px;
  color: #ffffff;
  letter-spacing: 0.5px;
}

.facts span {
  font-size: 12px;
  color: #7f97bd;
  letter-spacing: 1px;
}

/* ---------------- 右侧 ---------------- */

/*
  关键：右侧不再是「并排的一栏」，而是一张浮在底图之上的圆角卡片。
  backdrop-filter 只作用在这个圆角矩形内部，四周是圆角与投影自然收边，
  不会出现贯穿整个视口高度的模糊硬边 —— 那才是原先那条线的真正来源。
*/
.form-side {
  position: relative;
  z-index: 3;
  flex: 0 0 auto;
  width: clamp(360px, 31vw, 440px);
  margin-right: clamp(28px, 6vw, 112px);
  display: flex;
  align-items: center;
}

.card {
  width: 100%;
  padding: 38px 34px 30px;
  border-radius: 18px;
  /*
    半透明玻璃：0.58 的白 + 26px 背景模糊。
    透明度压到 0.6 以下，底图纹理能透出来，但 blur 把高频细节抹平，
    深色标题与输入框仍然清晰 —— 只降透明度不加模糊，文字会被底图花纹吃掉。
  */
  background: rgba(255, 255, 255, 0.58);
  border: 1px solid rgba(255, 255, 255, 0.5);
  box-shadow: 0 24px 60px rgba(4, 16, 38, 0.34);
  backdrop-filter: blur(26px) saturate(1.25);
  -webkit-backdrop-filter: blur(26px) saturate(1.25);
}

/*
  卡片透出来以后，输入框的纯白底会显得突兀（像贴在玻璃上的白卡片），
  这里一起降到 0.62，让整块保持同一种通透感
*/
.card :deep(.el-input__wrapper) {
  background-color: rgba(255, 255, 255, 0.62);
}

.card-head {
  margin-bottom: 26px;
}

.card-head h1 {
  margin: 0 0 8px;
  font-size: 26px;
  letter-spacing: 6px;
  font-weight: 600;
  color: var(--ink-900);
}

.card-head p {
  margin: 0;
  font-size: 13px;
  color: var(--ink-500);
}

.captcha-block {
  margin: 2px 0 14px;
}

.row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 20px;
}

.link {
  font-size: 13px;
  color: var(--brand-600);
  cursor: pointer;
}

.link:hover {
  text-decoration: underline;
}

.submit {
  width: 100%;
  height: 44px;
  font-size: 15px;
  letter-spacing: 6px;
  box-shadow: 0 8px 20px rgba(30, 94, 255, 0.28);
}

.card-foot {
  margin-top: 28px;
  font-size: 11.5px;
  color: var(--ink-300);
  text-align: center;
  letter-spacing: 0.3px;
}

/* 窄屏：隐藏视觉区，登录浮层居中（仍压在底图之上） */
@media (max-width: 1024px) {
  .visual {
    display: none;
  }

  .login-page {
    justify-content: center;
  }

  .form-side {
    width: min(420px, calc(100vw - 48px));
    margin-right: 0;
  }

  /* 窄屏没有左侧品牌区压暗，卡片直接压在照片中央，透明度略高一点保可读性 */
  .card {
    background: rgba(255, 255, 255, 0.72);
  }
}
</style>
