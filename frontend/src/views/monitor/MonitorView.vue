<template>
  <div class="mon-page">
    <div class="page-head">
      <div>
        <h2>监测详情</h2>
        <p class="sub">
          单台设备的监测曲线、报警记录与档案信息
          <template v-if="device">· 当前：{{ device.deviceName }}</template>
        </p>
      </div>
      <div class="head-right">
        <el-button :icon="Refresh" circle :loading="loading" @click="reloadCurrent" />
      </div>
    </div>

    <div class="body">
      <!-- 左侧设备列表 -->
      <aside class="dev-panel panel">
        <el-input
          v-model="keyword"
          placeholder="搜索名称 / 编号"
          clearable
          size="small"
          :prefix-icon="Search"
          class="search"
        />
        <div v-loading="listLoading" class="dev-list">
          <button
            v-for="d in filteredDevices"
            :key="d.id"
            type="button"
            class="dev-item"
            :class="{ active: d.id === currentId }"
            @click="selectDevice(d.id)"
          >
            <i class="dot" :class="statusClass(d.status)" />
            <div class="dev-main">
              <strong>{{ d.deviceName }}</strong>
              <span class="mono">{{ d.deviceNo }}</span>
            </div>
            <span v-if="d.alarm" class="flag">告警</span>
          </button>
          <div v-if="!filteredDevices.length && !listLoading" class="empty-mini">没有匹配的设备</div>
        </div>
      </aside>

      <!-- 右侧详情 -->
      <section v-if="device" class="detail">
        <div class="panel head-card">
          <div class="hc-main">
            <div class="hc-title">
              <h3>{{ device.deviceName }}</h3>
              <span class="badge" :class="statusClass(device.status)">
                <i />{{ statusText(device.status) }}
              </span>
              <el-tag v-if="device.calibrateFlag === 1" type="warning" size="small" effect="plain">需校准</el-tag>
              <el-tag v-if="device.armStatus === 0" type="info" size="small" effect="plain">撤防</el-tag>
            </div>
            <p class="hc-sub">
              <span class="mono">{{ device.deviceNo }}</span>
              <em>{{ device.typeName || '—' }}</em>
              <em>{{ groupText }}</em>
            </p>
            <p class="hc-addr">{{ device.address || '未填写安装地址' }}</p>
          </div>
          <div class="hc-meta">
            <div>
              <em>最后上报</em>
              <b>{{ device.lastReportAt || '—' }}</b>
            </div>
            <div>
              <em>本次在线</em>
              <b>{{ presenceText }}</b>
            </div>
            <div>
              <em>安装日期</em>
              <b>{{ device.installDate || '—' }}</b>
            </div>
          </div>
        </div>

        <div class="panel tabs-panel">
          <el-tabs v-model="tab">
            <!-- ==================== 监测数据 ==================== -->
            <el-tab-pane label="监测数据" name="data">
              <div class="toolbar">
                <el-radio-group v-model="rangeKey" size="small" @change="loadSeries">
                  <el-radio-button value="1h">近 1 小时</el-radio-button>
                  <el-radio-button value="6h">近 6 小时</el-radio-button>
                  <el-radio-button value="24h">近 24 小时</el-radio-button>
                  <el-radio-button value="7d">近 7 天</el-radio-button>
                </el-radio-group>
                <el-select v-model="bucket" size="small" class="bucket-sel" @change="loadSeries">
                  <el-option label="自动粒度" :value="0" />
                  <el-option label="1 分钟" :value="60" />
                  <el-option label="5 分钟" :value="300" />
                  <el-option label="1 小时" :value="3600" />
                </el-select>
                <span class="hint">共 {{ totalPoints }} 个数据点</span>
              </div>

              <div v-loading="seriesLoading" class="charts">
                <div v-for="m in metricCards" :key="m.key" class="chart-card">
                  <div class="cc-head">
                    <span>{{ m.label }}</span>
                    <b>{{ m.latest }}</b>
                  </div>
                  <BaseChart v-if="m.points.length" :option="chartOption(m)" height="148px" />
                  <div v-else class="cc-empty">该时段无数据</div>
                </div>
                <el-empty
                  v-if="!metricCards.length && !seriesLoading"
                  description="该设备没有数值型指标，先在设备管理中补充物模型"
                />
              </div>
            </el-tab-pane>

            <!-- ==================== 报警记录 ==================== -->
            <el-tab-pane name="alarm">
              <template #label>
                报警记录
                <span v-if="alarms.length" class="tab-count">{{ alarms.length }}</span>
              </template>
              <el-table :data="alarms" size="small" border stripe>
                <el-table-column label="级别" width="78" align="center">
                  <template #default="{ row }">
                    <span class="lv" :class="levelClass(row.level)">{{ levelText(row.level) }}</span>
                  </template>
                </el-table-column>
                <el-table-column prop="occurTime" label="发生时间" width="156" />
                <el-table-column label="指标" width="120">
                  <template #default="{ row }">{{ metricLabel(row.metricKey) }}</template>
                </el-table-column>
                <el-table-column label="触发值 / 阈值" width="180">
                  <template #default="{ row }">
                    <span class="mono">{{ metricText(row.metricKey, row.metricValue) }}</span>
                    <span class="th">/ {{ row.threshold == null ? '—' : metricText(row.metricKey, row.threshold) }}</span>
                  </template>
                </el-table-column>
                <el-table-column prop="ruleName" label="规则" min-width="130" show-overflow-tooltip />
                <el-table-column label="状态" width="86" align="center">
                  <template #default="{ row }">
                    <span class="badge" :class="alarmStatusClass(row.status)"><i />{{ alarmStatusText(row.status) }}</span>
                  </template>
                </el-table-column>
                <el-table-column label="处置人" width="86">
                  <template #default="{ row }">{{ row.handlerName || '—' }}</template>
                </el-table-column>
                <template #empty>
                  <div class="empty-mini">该设备没有报警记录</div>
                </template>
              </el-table>
              <p v-if="alarms.length" class="table-foot">
                <router-link :to="{ path: '/alarms', query: { keyword: device.deviceNo } }">
                  在报警管理中查看全部 →
                </router-link>
              </p>
            </el-tab-pane>

            <!-- ==================== 设备详情 ==================== -->
            <el-tab-pane label="设备详情" name="info">
              <el-descriptions :column="2" border size="small">
                <el-descriptions-item label="设备编号">
                  <span class="mono">{{ device.deviceNo }}</span>
                </el-descriptions-item>
                <el-descriptions-item label="设备名称">{{ device.deviceName }}</el-descriptions-item>
                <el-descriptions-item label="设备类型">{{ device.typeName || '—' }}</el-descriptions-item>
                <el-descriptions-item label="所属分组">{{ groupText }}</el-descriptions-item>
                <el-descriptions-item label="厂商">{{ device.vendorName || '—' }}</el-descriptions-item>
                <el-descriptions-item label="安装日期">{{ device.installDate || '—' }}</el-descriptions-item>
                <el-descriptions-item label="安装地址" :span="2">{{ device.address || '—' }}</el-descriptions-item>
                <el-descriptions-item label="经纬度">
                  {{ device.longitude }}, {{ device.latitude }}
                </el-descriptions-item>
                <el-descriptions-item label="布防状态">{{ device.armStatus === 1 ? '布防' : '撤防' }}</el-descriptions-item>
                <el-descriptions-item label="计量状态">{{ device.calibrateFlag === 1 ? '需校准' : '正常' }}</el-descriptions-item>
                <el-descriptions-item label="创建时间">{{ device.createTime || '—' }}</el-descriptions-item>
              </el-descriptions>

              <div class="payload">
                <h4>最近一次上报的指标</h4>
                <div v-if="metricEntries.length" class="tags">
                  <span v-for="e in metricEntries" :key="e.key" class="tag-item">
                    <em>{{ e.label }}</em>
                    <b>{{ e.value }}</b>
                  </span>
                </div>
                <p v-else class="empty-mini">还没有上报过数据</p>
              </div>
            </el-tab-pane>
          </el-tabs>
        </div>
      </section>

      <section v-else class="panel no-select">
        <el-empty description="从左侧选择一台设备查看监测详情" />
      </section>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Refresh, Search } from '@element-plus/icons-vue'
import BaseChart from '@/components/BaseChart.vue'
import { fetchDevice, fetchDevicePage } from '@/api/device'
import { fetchAlarmPage } from '@/api/alarm'
import { fetchPresence, fetchSeries } from '@/api/telemetry'
import { metricEntries as metricEntriesOf, metricLabel, metricText } from '@/utils/metrics'

const route = useRoute()
const router = useRouter()

/** 这些字段是 0/1 状态位，画成折线没有意义，不进图表区 */
const FLAG_KEYS = new Set(['overPressure', 'underVoltage', 'vibration'])

/** 每类时间范围对应的回溯时长与默认聚合粒度 */
const RANGES = {
  '1h': { hours: 1, bucket: 0 },
  '6h': { hours: 6, bucket: 0 },
  '24h': { hours: 24, bucket: 0 },
  '7d': { hours: 24 * 7, bucket: 3600 }
}

const loading = ref(false)
const listLoading = ref(false)
const seriesLoading = ref(false)

const keyword = ref('')
const devices = ref([])
const currentId = ref(null)
const device = ref(null)
const alarms = ref([])
const presence = ref(null)
const seriesMap = ref({})

const TAB_NAMES = ['data', 'alarm', 'info']
// 支持 /monitor?deviceId=3&tab=alarm 直达某个 Tab，便于从报警页跳过来落到记录页
const tab = ref(TAB_NAMES.includes(route.query.tab) ? String(route.query.tab) : 'data')
const rangeKey = ref('6h')
const bucket = ref(0)

/* ---------------- 计算属性 ---------------- */

const filteredDevices = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) {
    return devices.value
  }
  return devices.value.filter(
    (d) =>
      (d.deviceName || '').toLowerCase().includes(kw) ||
      (d.deviceNo || '').toLowerCase().includes(kw)
  )
})

/** 参与画图的指标：排除状态位，保留有数值的字段 */
const metricKeys = computed(() => {
  const metrics = device.value?.metrics || {}
  return Object.keys(metrics).filter((k) => !FLAG_KEYS.has(k))
})

const metricCards = computed(() =>
  metricKeys.value.map((key) => {
    const series = seriesMap.value[key] || { points: [] }
    return {
      key,
      label: metricLabel(key),
      latest: metricText(key, device.value?.metrics?.[key]),
      points: series.points || []
    }
  })
)

const totalPoints = computed(() =>
  metricCards.value.reduce((sum, m) => sum + m.points.reduce((s, p) => s + (p.count || 0), 0), 0)
)

const metricEntries = computed(() => metricEntriesOf(device.value?.metrics))

/**
 * 分组名。
 *
 * <p>用后端算好的 {@code groupFullName}（「排水 / 污水管网」）。
 * 不要用 {@code groupPath}：那是 {@code /4/5/} 这种 id 链，摆在界面上就是几个数字。
 */
const groupText = computed(() => device.value?.groupFullName || device.value?.groupName || '未分组')

const presenceText = computed(() => {
  const p = presence.value
  if (!p) {
    return '—'
  }
  if (!p.online) {
    return p.reason ? `离线（${p.reason}）` : '离线'
  }
  const m = Number(p.minutes)
  if (!Number.isFinite(m) || m < 0) {
    return '—'
  }
  if (m < 60) {
    return `${m} 分钟`
  }
  const h = Math.floor(m / 60)
  return h < 24 ? `${h} 小时 ${m % 60} 分` : `${Math.floor(h / 24)} 天 ${h % 24} 小时`
})

/* ---------------- 图表 ---------------- */

function chartOption(card) {
  const points = card.points
  // 跨度超过一天时把日期也带上，否则「06:00」到底是哪天的说不清
  const withDate = RANGES[rangeKey.value].hours > 24
  const labels = points.map((p) => {
    const t = (p.time || '').slice(5)
    return withDate ? t : t.slice(6)
  })

  return {
    grid: { left: 6, right: 10, top: 10, bottom: 2, containLabel: true },
    tooltip: {
      trigger: 'axis',
      // 图上只画均值，最小/最大放在 tooltip 里：三条线叠在一起反而看不清
      formatter: (params) => {
        const i = params[0].dataIndex
        const p = points[i]
        return `${p.time}<br/>均值 <b>${fmt(p.avg)}</b><br/>最小 ${fmt(p.min)} · 最大 ${fmt(p.max)}<br/>样本 ${p.count} 个`
      }
    },
    xAxis: {
      type: 'category',
      data: labels,
      boundaryGap: false,
      axisLine: { lineStyle: { color: '#e6eaf2' } },
      axisLabel: { color: '#9aa8bd', fontSize: 10, interval: 'auto' },
      axisTick: { show: false }
    },
    yAxis: {
      type: 'value',
      scale: true,
      splitLine: { lineStyle: { color: '#f2f5fa' } },
      axisLabel: { color: '#9aa8bd', fontSize: 10 },
      axisLine: { show: false },
      axisTick: { show: false }
    },
    series: [
      {
        type: 'line',
        smooth: true,
        symbol: 'none',
        lineStyle: { width: 1.8, color: '#1e5eff' },
        areaStyle: {
          color: {
            type: 'linear',
            x: 0, y: 0, x2: 0, y2: 1,
            colorStops: [
              { offset: 0, color: 'rgba(30,94,255,0.22)' },
              { offset: 1, color: 'rgba(30,94,255,0.02)' }
            ]
          }
        },
        data: points.map((p) => Number(p.avg))
      }
    ]
  }
}

function fmt(v) {
  const n = Number(v)
  return Number.isFinite(n) ? Number(n.toFixed(3)).toString() : '—'
}

/* ---------------- 展示辅助 ---------------- */

function statusClass(status) {
  return status === 1 ? 'online' : status === 2 ? 'disabled' : 'offline'
}

function statusText(status) {
  return status === 1 ? '在线' : status === 2 ? '禁用' : '离线'
}

const LEVEL_CLS = { 1: 'lv-1', 2: 'lv-2', 3: 'lv-3', 4: 'lv-4' }
const LEVEL_TXT = { 1: '提示', 2: '一般', 3: '严重', 4: '紧急' }
const ALARM_ST_CLS = { 0: 'st-pending', 1: 'st-processing', 2: 'st-handled', 3: 'st-false' }
const ALARM_ST_TXT = { 0: '待处理', 1: '处置中', 2: '已处置', 3: '误报' }

function levelClass(level) {
  return LEVEL_CLS[level] || ''
}

function levelText(level) {
  return LEVEL_TXT[level] || '—'
}

function alarmStatusClass(status) {
  return ALARM_ST_CLS[status] || ''
}

function alarmStatusText(status) {
  return ALARM_ST_TXT[status] || '—'
}

/* ---------------- 数据加载 ---------------- */

async function loadDevices() {
  listLoading.value = true
  try {
    const data = await fetchDevicePage({ pageNum: 1, pageSize: 200 })
    devices.value = data.records || []
  } catch (e) {
    devices.value = []
  } finally {
    listLoading.value = false
  }
}

async function loadDevice(id) {
  try {
    device.value = await fetchDevice(id)
  } catch (e) {
    device.value = null
  }
}

async function loadAlarms(id) {
  try {
    const data = await fetchAlarmPage({ deviceId: id, pageNum: 1, pageSize: 20 })
    alarms.value = data.records || []
  } catch (e) {
    alarms.value = []
  }
}

async function loadPresence(id) {
  try {
    presence.value = await fetchPresence(id)
  } catch (e) {
    // 没有上下线流水时接口可能返回空，界面显示「—」即可
    presence.value = null
  }
}

/**
 * 逐指标拉趋势。
 *
 * <p>一次请求一个指标，而不是让后端一次返回全部指标：
 * 不同指标可能在不同时段有数据（比如温度只在冬天上报），
 * 合成一个接口后端的聚合 SQL 会变成一堆 LEFT JOIN，不如多几个小请求直白。
 * 指标数量是个位数，并发发出去对服务端毫无压力。
 */
async function loadSeries() {
  if (!currentId.value) {
    return
  }
  const hours = RANGES[rangeKey.value].hours
  const to = new Date()
  const from = new Date(to.getTime() - hours * 3600 * 1000)
  const fmtTime = (d) => {
    const p = (n) => String(n).padStart(2, '0')
    return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
  }
  const bucketSeconds = bucket.value || RANGES[rangeKey.value].bucket || undefined

  seriesLoading.value = true
  try {
    const results = await Promise.all(
      metricKeys.value.map((key) =>
        fetchSeries({
          deviceId: currentId.value,
          metric: key,
          from: fmtTime(from),
          to: fmtTime(to),
          bucketSeconds
        }).catch(() => ({ points: [] }))
      )
    )
    const map = {}
    metricKeys.value.forEach((key, i) => {
      map[key] = results[i] || { points: [] }
    })
    seriesMap.value = map
  } finally {
    seriesLoading.value = false
  }
}

async function reloadCurrent() {
  if (!currentId.value) {
    return
  }
  loading.value = true
  try {
    await Promise.all([
      loadDevice(currentId.value),
      loadAlarms(currentId.value),
      loadPresence(currentId.value)
    ])
    await loadSeries()
  } finally {
    loading.value = false
  }
}

function selectDevice(id) {
  if (id === currentId.value) {
    return
  }
  currentId.value = id
  // 写回地址栏：刷新页面、复制链接给同事，都能直接落到这台设备
  router.replace({ path: '/monitor', query: { deviceId: id } })
  seriesMap.value = {}
  reloadCurrent()
}

/**
 * 指标变了要重新拉曲线。
 *
 * <p>放 watch 里而不是每个调用点都调一次：切设备、切时间范围、
 * 切聚合粒度都会改到这些值，散着写必然会漏一处。
 */
watch(
  () => device.value?.id,
  (id) => {
    if (id) {
      loadSeries()
    }
  }
)

onMounted(async () => {
  await loadDevices()
  const fromQuery = Number(route.query.deviceId)
  const first = devices.value.find((d) => d.id === fromQuery) || devices.value[0]
  if (first) {
    currentId.value = first.id
    await reloadCurrent()
  }
})
</script>

<style scoped>
.mon-page {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.body {
  display: flex;
  gap: 12px;
  align-items: stretch;
}

/* ---------------- 左侧设备列表 ---------------- */

.dev-panel {
  width: 248px;
  flex: none;
  display: flex;
  flex-direction: column;
  padding: 12px 10px;
  height: calc(100vh - 150px);
}

.search {
  margin-bottom: 8px;
}

.dev-list {
  flex: 1;
  overflow-y: auto;
}

.dev-item {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  padding: 8px 8px;
  margin-bottom: 2px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  text-align: left;
  cursor: pointer;
  transition: background 0.15s ease;
}

.dev-item:hover {
  background: #f5f8ff;
}

.dev-item.active {
  background: #eef3ff;
  box-shadow: inset 3px 0 0 var(--brand-600);
}

.dev-item .dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  flex: none;
}

.dot.online {
  background: #12b76a;
}

.dot.offline {
  background: #9aa8bd;
}

.dot.disabled {
  background: #f04438;
}

.dev-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  line-height: 1.4;
}

.dev-main strong {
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

.flag {
  flex: none;
  font-size: 10.5px;
  padding: 0 5px;
  border-radius: 3px;
  color: #b42318;
  background: #fef3f2;
}

/* ---------------- 右侧详情 ---------------- */

.detail {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.head-card {
  display: flex;
  justify-content: space-between;
  gap: 24px;
  padding: 14px 18px;
}

.hc-title {
  display: flex;
  align-items: center;
  gap: 10px;
}

.hc-title h3 {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: var(--ink-900);
}

.hc-sub {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 6px 0 0;
  font-size: 12.5px;
  color: var(--ink-500);
}

.hc-sub em {
  font-style: normal;
  padding: 0 8px;
  border-left: 1px solid var(--line);
}

.hc-addr {
  margin: 6px 0 0;
  font-size: 12px;
  color: var(--ink-300);
}

.hc-meta {
  display: flex;
  gap: 26px;
  flex: none;
}

.hc-meta div {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.hc-meta em {
  font-style: normal;
  font-size: 11.5px;
  color: var(--ink-300);
}

.hc-meta b {
  font-size: 12.5px;
  font-weight: 500;
  color: var(--ink-900);
}

.badge {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 1px 8px 1px 7px;
  border-radius: 20px;
  font-size: 12px;
  line-height: 18px;
  white-space: nowrap;
}

.badge i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
  flex: none;
}

.badge.online {
  color: #087443;
  background: #e9f9f1;
}

.badge.offline {
  color: #5a6b85;
  background: #eef1f6;
}

.badge.disabled {
  color: #b42318;
  background: #fef3f2;
}

.st-pending {
  color: #b42318;
  background: #fef3f2;
}

.st-processing {
  color: #93540a;
  background: #fff6e8;
}

.st-handled {
  color: #087443;
  background: #e9f9f1;
}

.st-false {
  color: #5a6b85;
  background: #eef1f6;
}

/* ---------------- Tab ---------------- */

.tabs-panel {
  flex: 1;
  min-height: 0;
  padding: 6px 16px 14px;
}

.toolbar {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.bucket-sel {
  width: 118px;
}

.hint {
  font-size: 12px;
  color: var(--ink-300);
}

.charts {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(300px, 1fr));
  gap: 12px;
}

.chart-card {
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 8px 10px 4px;
}

.cc-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 2px;
}

.cc-head span {
  font-size: 12.5px;
  color: var(--ink-500);
}

.cc-head b {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 13px;
  color: var(--ink-900);
}

.cc-empty {
  height: 148px;
  display: grid;
  place-items: center;
  font-size: 12px;
  color: var(--ink-300);
}

.tab-count {
  display: inline-block;
  margin-left: 4px;
  padding: 0 5px;
  border-radius: 8px;
  background: #eef3ff;
  color: var(--brand-600);
  font-size: 11px;
  line-height: 16px;
}

.th {
  color: var(--ink-300);
  font-size: 11.5px;
}

.table-foot {
  margin: 10px 0 0;
  text-align: right;
}

.table-foot a {
  font-size: 12px;
  color: var(--brand-600);
  text-decoration: none;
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

/* ---------------- 设备详情 ---------------- */

.payload {
  margin-top: 16px;
}

.payload h4 {
  margin: 0 0 8px;
  font-size: 13px;
  font-weight: 600;
  color: var(--ink-900);
}

.tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.tag-item {
  display: inline-flex;
  align-items: baseline;
  gap: 6px;
  padding: 4px 10px;
  border-radius: 8px;
  background: #f5f7fb;
  font-size: 12px;
}

.tag-item em {
  font-style: normal;
  color: var(--ink-500);
}

.tag-item b {
  font-family: 'JetBrains Mono', Consolas, monospace;
  color: var(--ink-900);
}

.no-select {
  flex: 1;
  display: grid;
  place-items: center;
}

.empty-mini {
  padding: 22px 0;
  text-align: center;
  font-size: 12.5px;
  color: var(--ink-300);
}

@media (max-width: 1100px) {
  .dev-panel {
    display: none;
  }
}
</style>
