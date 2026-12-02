<template>
  <div class="ov-page">
    <div class="page-head">
      <div>
        <h2>监测概览</h2>
        <p class="sub">
          {{ deviceStats.total || 0 }} 台设备 ·
          在线 <b class="ok">{{ deviceStats.online || 0 }}</b> ·
          离线 <b :class="{ hot: deviceStats.offline > 0 }">{{ deviceStats.offline || 0 }}</b> ·
          未闭环告警 <b :class="{ hot: openAlarm > 0 }">{{ openAlarm }}</b> 条
        </p>
      </div>
      <div class="head-right">
        <el-radio-group v-model="days" size="small" @change="loadTrend">
          <el-radio-button :value="7">近 7 天</el-radio-button>
          <el-radio-button :value="14">近 14 天</el-radio-button>
          <el-radio-button :value="30">近 30 天</el-radio-button>
        </el-radio-group>
        <el-button :icon="Refresh" circle :loading="loading" @click="reloadAll" />
      </div>
    </div>

    <!-- 6 个 KPI：回答「有多少设备、多少告警、处置得快不快」 -->
    <div class="stats">
      <div v-for="c in kpis" :key="c.key" class="stat" :class="c.tone">
        <div class="stat-top">
          <span>{{ c.label }}</span>
          <el-icon><component :is="c.icon" /></el-icon>
        </div>
        <strong class="num">{{ c.value }}</strong>
        <em>{{ c.hint }}</em>
      </div>
    </div>

    <!-- 第二行：趋势 + 处置分布 -->
    <div class="row row-2">
      <section class="panel chart-panel">
        <div class="panel-head">
          <h3>报警趋势</h3>
          <span class="legend-hint">柱=新增告警，线=当日未闭环</span>
        </div>
        <BaseChart :option="trendOption" height="248px" />
      </section>

      <section class="panel chart-panel">
        <div class="panel-head">
          <h3>处置状态分布</h3>
          <span class="legend-hint">共 {{ alarmStats.total || 0 }} 条</span>
        </div>
        <BaseChart :option="disposeOption" height="248px" />
      </section>
    </div>

    <!-- 第三行：排行 + 设备状态 + 链路自检 -->
    <div class="row row-3">
      <section class="panel">
        <div class="panel-head">
          <h3>高发设备排行</h3>
          <span class="legend-hint">按未闭环数排序</span>
        </div>
        <div v-if="topDevices.length" class="rank">
          <router-link
            v-for="(d, i) in topDevices"
            :key="d.deviceId"
            :to="{ path: '/monitor', query: { deviceId: d.deviceId } }"
            class="rank-item"
          >
            <em class="rank-no" :class="{ top: i < 3 }">{{ i + 1 }}</em>
            <div class="rank-main">
              <strong>{{ d.deviceName }}</strong>
              <span class="mono">{{ d.deviceNo }}</span>
            </div>
            <span class="rank-num">
              <b :class="d.openCount > 0 ? 'hot' : ''">{{ d.openCount }}</b>/{{ d.total }}
            </span>
          </router-link>
        </div>
        <div v-else class="empty-mini">近 {{ days }} 天没有告警记录</div>
      </section>

      <section class="panel chart-panel">
        <div class="panel-head">
          <h3>设备状态</h3>
          <span class="legend-hint">在线率 {{ onlineRate }}%</span>
        </div>
        <BaseChart :option="deviceOption" height="212px" />
      </section>

      <section class="panel">
        <div class="panel-head">
          <h3>接入链路</h3>
          <span class="legend-hint">MQTT → 入库</span>
        </div>
        <div class="link-rows">
          <div class="link-row">
            <span>MQTT 连接</span>
            <b :class="telemetry.mqttConnected ? 'ok' : 'hot'">
              <i class="dot" :class="telemetry.mqttConnected ? 'on' : 'off'" />
              {{ telemetry.mqttConnected ? '已连接' : '未连接' }}
            </b>
          </div>
          <div class="link-row">
            <span>Broker</span>
            <b class="mono">{{ telemetry.brokerUrl || '—' }}</b>
          </div>
          <div class="link-row">
            <span>今日入库</span>
            <b>{{ formatNum(telemetry.todayPoints) }} 点</b>
          </div>
          <div class="link-row">
            <span>本进程收报</span>
            <b>{{ formatNum(telemetry.receivedMessages) }} 条</b>
          </div>
          <div class="link-row">
            <span>丢弃</span>
            <b :class="telemetry.droppedMessages > 0 ? 'hot' : ''">{{ telemetry.droppedMessages || 0 }}</b>
          </div>
          <div class="link-row">
            <span>队列积压</span>
            <b :class="telemetry.queueSize > 100 ? 'hot' : ''">{{ telemetry.queueSize || 0 }}</b>
          </div>
        </div>
        <p v-if="telemetryUnavailable" class="link-warn">接入服务不可用，数据可能已停止更新</p>
      </section>
    </div>

    <!-- 第四行：最新未闭环告警 -->
    <section class="panel">
      <div class="panel-head">
        <h3>最新未闭环告警</h3>
        <router-link class="more" to="/alarms">全部告警 →</router-link>
      </div>
      <el-table :data="recentAlarms" size="small" border stripe @row-click="goAlarm">
        <el-table-column label="级别" width="80" align="center">
          <template #default="{ row }">
            <span class="lv" :class="levelClass(row.level)">{{ levelText(row.level) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="设备" min-width="200">
          <template #default="{ row }">
            <div class="cell-name">
              <strong>{{ row.deviceName }}</strong>
              <span class="mono">{{ row.deviceNo }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="触发指标" width="180">
          <template #default="{ row }">
            {{ metricLabel(row.metricKey) }}
            <span class="mono">{{ metricText(row.metricKey, row.metricValue) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="occurTime" label="发生时间" width="150" />
        <el-table-column label="状态" width="86" align="center">
          <template #default="{ row }">{{ row.status === 0 ? '待处理' : '处置中' }}</template>
        </el-table-column>
        <template #empty>
          <div class="empty-mini">当前没有未闭环告警</div>
        </template>
      </el-table>
    </section>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Bell, CircleCheck, Clock, Cpu, Refresh, TrendCharts, Warning } from '@element-plus/icons-vue'
import BaseChart from '@/components/BaseChart.vue'
import { fetchDeviceStats } from '@/api/device'
import { fetchAlarmPage, fetchAlarmStats, fetchAlarmTrend, fetchTopDevices } from '@/api/alarm'
import { fetchTelemetryStats } from '@/api/telemetry'
import { metricLabel, metricText } from '@/utils/metrics'

const router = useRouter()

const loading = ref(false)
const days = ref(7)
const telemetryUnavailable = ref(false)

const deviceStats = reactive({})
const alarmStats = reactive({})
const telemetry = reactive({})
const trend = ref([])
const topDevices = ref([])
const recentAlarms = ref([])

/** 概览页停留时间长，30 秒自动拉一次，避免数字一直停在进页面那一刻 */
let timer = null

const openAlarm = computed(() => (alarmStats.pending || 0) + (alarmStats.processing || 0))

const onlineRate = computed(() => {
  const total = deviceStats.total || 0
  if (!total) {
    return '0.0'
  }
  return (((deviceStats.online || 0) / total) * 100).toFixed(1)
})

const kpis = computed(() => [
  {
    key: 'total',
    label: '设备总数',
    value: deviceStats.total || 0,
    hint: `已接入台账 · ${deviceStats.disabled || 0} 台禁用`,
    tone: 'tone-brand',
    icon: Cpu
  },
  {
    key: 'online',
    label: '在线率',
    value: `${onlineRate.value}%`,
    hint: `${deviceStats.online || 0} 台在线`,
    tone: 'tone-ok',
    icon: CircleCheck
  },
  {
    key: 'offline',
    label: '离线设备',
    value: deviceStats.offline || 0,
    hint: '超过 5 分钟未上报',
    tone: deviceStats.offline > 0 ? 'tone-danger' : 'tone-plain',
    icon: Warning
  },
  {
    key: 'today',
    label: '今日告警',
    value: alarmStats.todayNew || 0,
    hint: `严重及以上未闭环 ${alarmStats.severeOpen || 0}`,
    tone: 'tone-warn',
    icon: Bell
  },
  {
    key: 'open',
    label: '未闭环告警',
    value: openAlarm.value,
    hint: `待处理 ${alarmStats.pending || 0} 条`,
    tone: openAlarm.value > 0 ? 'tone-danger' : 'tone-plain',
    icon: Clock
  },
  {
    key: 'avg',
    label: '平均处置时长',
    value: durationText(alarmStats.avgHandleMinutes),
    hint: '仅统计已闭环样本',
    tone: 'tone-plain',
    icon: TrendCharts
  }
])

/* ---------------- 图表配置 ---------------- */

const AXIS_STYLE = {
  axisLine: { lineStyle: { color: '#e6eaf2' } },
  axisLabel: { color: '#9aa8bd', fontSize: 11 },
  axisTick: { show: false }
}

const trendOption = computed(() => {
  const labels = trend.value.map((p) => (p.bucket || '').slice(5, 10))
  return {
    grid: { left: 8, right: 16, top: 30, bottom: 4, containLabel: true },
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    legend: {
      right: 0,
      top: 0,
      itemWidth: 10,
      itemHeight: 10,
      textStyle: { fontSize: 11, color: '#5a6b85' }
    },
    xAxis: { type: 'category', data: labels, ...AXIS_STYLE },
    yAxis: {
      type: 'value',
      minInterval: 1,
      splitLine: { lineStyle: { color: '#f0f3f8' } },
      ...AXIS_STYLE
    },
    series: [
      {
        name: '新增告警',
        type: 'bar',
        barMaxWidth: 22,
        itemStyle: { color: '#8fb2ff', borderRadius: [3, 3, 0, 0] },
        data: trend.value.map((p) => p.total)
      },
      {
        name: '未闭环',
        type: 'line',
        smooth: true,
        symbol: 'circle',
        symbolSize: 5,
        itemStyle: { color: '#f04438' },
        lineStyle: { width: 2 },
        data: trend.value.map((p) => p.openCount)
      }
    ]
  }
})

const disposeOption = computed(() => ({
  tooltip: { trigger: 'item' },
  legend: {
    orient: 'vertical',
    right: 4,
    top: 'center',
    itemWidth: 9,
    itemHeight: 9,
    textStyle: { fontSize: 11, color: '#5a6b85' }
  },
  series: [
    {
      type: 'pie',
      radius: ['48%', '72%'],
      center: ['38%', '52%'],
      label: { show: false },
      data: [
        { name: '待处理', value: alarmStats.pending || 0, itemStyle: { color: '#f04438' } },
        { name: '处置中', value: alarmStats.processing || 0, itemStyle: { color: '#f79009' } },
        { name: '已处置', value: alarmStats.handled || 0, itemStyle: { color: '#12b76a' } },
        { name: '误报', value: alarmStats.falseAlarm || 0, itemStyle: { color: '#9aa8bd' } }
      ]
    }
  ]
}))

const deviceOption = computed(() => ({
  tooltip: { trigger: 'item' },
  legend: {
    orient: 'vertical',
    right: 4,
    top: 'center',
    itemWidth: 9,
    itemHeight: 9,
    textStyle: { fontSize: 11, color: '#5a6b85' }
  },
  series: [
    {
      type: 'pie',
      radius: ['46%', '70%'],
      center: ['38%', '52%'],
      label: { show: false },
      data: [
        { name: '在线', value: deviceStats.online || 0, itemStyle: { color: '#12b76a' } },
        { name: '离线', value: deviceStats.offline || 0, itemStyle: { color: '#9aa8bd' } },
        { name: '禁用', value: deviceStats.disabled || 0, itemStyle: { color: '#e6eaf2' } }
      ]
    }
  ]
}))

/* ---------------- 展示辅助 ---------------- */

const LEVEL_CLS = { 1: 'lv-1', 2: 'lv-2', 3: 'lv-3', 4: 'lv-4' }
const LEVEL_TXT = { 1: '提示', 2: '一般', 3: '严重', 4: '紧急' }

function levelClass(level) {
  return LEVEL_CLS[level] || ''
}

function levelText(level) {
  return LEVEL_TXT[level] || '—'
}

function durationText(minutes) {
  const m = Number(minutes)
  if (!Number.isFinite(m) || m <= 0) {
    return '—'
  }
  if (m < 60) {
    return `${m} 分钟`
  }
  const h = Math.floor(m / 60)
  return m % 60 ? `${h} 小时 ${m % 60} 分` : `${h} 小时`
}

function formatNum(n) {
  const v = Number(n)
  return Number.isFinite(v) ? v.toLocaleString('zh-CN') : '—'
}

function goAlarm(row) {
  router.push({ path: '/alarms', query: { id: row.id } })
}

/* ---------------- 加载 ---------------- */

async function loadTrend() {
  try {
    trend.value = await fetchAlarmTrend({ days: days.value, unit: 'day' })
    topDevices.value = await fetchTopDevices({ days: days.value, limit: 6 })
  } catch (e) {
    trend.value = []
    topDevices.value = []
  }
}

async function loadBase() {
  loading.value = true
  try {
    const [d, a] = await Promise.all([fetchDeviceStats(), fetchAlarmStats()])
    Object.assign(deviceStats, d || {})
    Object.assign(alarmStats, a || {})
  } catch (e) {
    // 拦截器已提示，保留上一次数据
  } finally {
    loading.value = false
  }

  try {
    const t = await fetchTelemetryStats()
    Object.assign(telemetry, t || {})
    telemetryUnavailable.value = false
  } catch (e) {
    // 接入服务挂了不影响概览其它部分，但必须让用户看见「数据可能停了」
    telemetryUnavailable.value = true
  }

  try {
    const recent = await fetchAlarmPage({ onlyOpen: true, pageSize: 5, pageNum: 1 })
    recentAlarms.value = recent.records || []
  } catch (e) {
    recentAlarms.value = []
  }
}

function reloadAll() {
  loadBase()
  loadTrend()
}

onMounted(() => {
  reloadAll()
  timer = setInterval(loadBase, 30000)
})

onBeforeUnmount(() => {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
})
</script>

<style scoped>
.ov-page {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.head-right {
  display: flex;
  align-items: center;
  gap: 10px;
}

.sub b {
  font-weight: 600;
  color: var(--ink-900);
}

.sub b.ok {
  color: #087443;
}

.sub b.hot,
.hot {
  color: var(--danger) !important;
}

.ok {
  color: #087443;
}

/* ---------------- KPI ---------------- */

.stats {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 10px;
}

.stat {
  background: #fff;
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-card);
  padding: 12px 14px 10px;
  border-top: 2px solid transparent;
}

.stat.tone-brand {
  border-top-color: var(--brand-500);
}

.stat.tone-ok {
  border-top-color: var(--ok);
}

.stat.tone-warn {
  border-top-color: var(--warn);
}

.stat.tone-danger {
  border-top-color: var(--danger);
}

.stat.tone-plain {
  border-top-color: var(--ink-300);
}

.stat-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12.5px;
  color: var(--ink-500);
}

.stat-top .el-icon {
  font-size: 15px;
  opacity: 0.75;
}

.stat strong {
  display: block;
  margin: 6px 0 2px;
  font-size: 23px;
  font-weight: 600;
  line-height: 1.15;
  color: var(--ink-900);
}

.stat em {
  font-style: normal;
  font-size: 11.5px;
  color: var(--ink-300);
}

/* ---------------- 布局 ---------------- */

.row {
  display: grid;
  gap: 12px;
}

.row-2 {
  grid-template-columns: minmax(0, 2fr) minmax(0, 1fr);
}

.row-3 {
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr) minmax(0, 1fr);
}

.panel {
  background: #fff;
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-card);
  padding: 14px 16px;
  min-width: 0;
}

.chart-panel {
  display: flex;
  flex-direction: column;
}

.panel-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 6px;
}

.panel-head h3 {
  margin: 0;
  font-size: 14px;
  font-weight: 600;
  color: var(--ink-900);
}

.legend-hint {
  font-size: 11.5px;
  color: var(--ink-300);
}

.more {
  font-size: 12px;
  color: var(--brand-600);
  text-decoration: none;
}

/* ---------------- 排行 ---------------- */

.rank {
  display: flex;
  flex-direction: column;
  gap: 2px;
  margin-top: 4px;
}

.rank-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 7px 6px;
  border-radius: 8px;
  text-decoration: none;
  color: inherit;
  transition: background 0.15s ease;
}

.rank-item:hover {
  background: #f5f8ff;
}

.rank-no {
  width: 20px;
  height: 20px;
  flex: none;
  border-radius: 6px;
  background: #eef1f6;
  color: #5a6b85;
  font-style: normal;
  font-size: 11.5px;
  line-height: 20px;
  text-align: center;
}

.rank-no.top {
  background: #eef3ff;
  color: var(--brand-600);
  font-weight: 600;
}

.rank-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  line-height: 1.45;
}

.rank-main strong {
  font-size: 12.5px;
  font-weight: 500;
  color: var(--ink-900);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.mono {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 11px;
  color: var(--ink-300);
}

.rank-num {
  font-size: 12px;
  color: var(--ink-300);
  flex: none;
}

.rank-num b {
  font-size: 13px;
  color: var(--ink-700);
}

/* ---------------- 链路自检 ---------------- */

.link-rows {
  display: flex;
  flex-direction: column;
  gap: 9px;
  margin-top: 8px;
}

.link-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12.5px;
  color: var(--ink-500);
}

.link-row b {
  font-weight: 500;
  color: var(--ink-900);
}

.link-row .dot {
  display: inline-block;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  margin-right: 5px;
  vertical-align: middle;
}

.dot.on {
  background: #12b76a;
  box-shadow: 0 0 6px rgba(18, 183, 106, 0.6);
}

.dot.off {
  background: #f04438;
}

.link-warn {
  margin: 10px 0 0;
  padding: 6px 9px;
  border-radius: 6px;
  background: #fef3f2;
  color: #b42318;
  font-size: 11.5px;
}

/* ---------------- 表格 ---------------- */

.cell-name {
  display: flex;
  flex-direction: column;
  line-height: 1.45;
}

.cell-name strong {
  font-weight: 500;
  color: var(--ink-900);
}

.lv {
  display: inline-block;
  min-width: 42px;
  padding: 1px 7px;
  border-radius: 4px;
  font-size: 12px;
  line-height: 18px;
  border: 1px solid transparent;
}

.lv-1 {
  color: #1a56b8;
  background: #eef3ff;
  border-color: #c2d4ff;
}

.lv-2 {
  color: #93540a;
  background: #fff6e8;
  border-color: #fde0b0;
}

.lv-3 {
  color: #b42318;
  background: #fef3f2;
  border-color: #fcd5d1;
}

.lv-4 {
  color: #fff;
  background: #d92d20;
  border-color: #d92d20;
  font-weight: 600;
}

.empty-mini {
  padding: 22px 0;
  text-align: center;
  font-size: 12.5px;
  color: var(--ink-300);
}

@media (max-width: 1400px) {
  .stats {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }

  .row-3 {
    grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  }
}

@media (max-width: 1100px) {
  .row-2,
  .row-3 {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
