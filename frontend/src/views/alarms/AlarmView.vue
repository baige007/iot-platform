<template>
  <div class="alarm-page">
    <div class="page-head">
      <div>
        <h2>报警管理</h2>
        <p class="sub">
          共 {{ stats.total || 0 }} 条告警，其中
          <b :class="{ hot: stats.pending > 0 }">{{ stats.pending || 0 }}</b> 条待处理、
          <b>{{ openCount }}</b> 条未闭环
        </p>
      </div>
      <div class="head-right">
        <el-button :icon="Refresh" circle :loading="loading" @click="reloadAll" />
      </div>
    </div>

    <!-- 6 个统计卡：前三个回答「有多少」，后三个回答「有多严重 / 多快」 -->
    <div class="stats">
      <div v-for="c in statCards" :key="c.key" class="stat" :class="c.tone">
        <div class="stat-top">
          <span>{{ c.label }}</span>
          <el-icon><component :is="c.icon" /></el-icon>
        </div>
        <strong class="num">{{ c.value }}</strong>
        <em>{{ c.hint }}</em>
      </div>
    </div>

    <section class="panel list-panel">
      <div class="filters">
        <el-input
          v-model="query.keyword"
          placeholder="搜索设备名称 / 编号"
          clearable
          :prefix-icon="Search"
          class="f-key"
          @keyup.enter="search"
          @clear="search"
        />
        <el-select v-model="query.level" placeholder="全部级别" clearable class="f-sel" @change="search">
          <el-option v-for="(m, k) in LEVELS" :key="k" :label="m.text" :value="Number(k)" />
        </el-select>
        <el-select
          v-model="query.status"
          placeholder="全部状态"
          clearable
          class="f-sel"
          :disabled="query.onlyOpen"
          @change="search"
        >
          <el-option v-for="(m, k) in STATUSES" :key="k" :label="m.text" :value="Number(k)" />
        </el-select>
        <el-date-picker
          v-model="query.range"
          type="datetimerange"
          range-separator="至"
          start-placeholder="开始时间"
          end-placeholder="结束时间"
          value-format="YYYY-MM-DD HH:mm:ss"
          class="f-range"
          @change="search"
        />
        <el-checkbox v-model="query.onlyOpen" label="只看未闭环" @change="onOnlyOpenChange" />
        <el-button type="primary" plain :icon="Search" @click="search">查询</el-button>
        <el-button :icon="RefreshLeft" @click="resetQuery">重置</el-button>
      </div>

      <!-- 批量操作栏：勾选后才出现，不占常驻空间。
           四个动作对应后端同一个 /batch 接口，逐条执行、逐条返回结果 -->
      <div v-if="selected.length" class="batch-bar">
        <span class="batch-count">已选 <b>{{ selected.length }}</b> 条</span>
        <el-button size="small" type="primary" plain :loading="batchBusy" @click="confirmBatch('confirm', '批量确认')">
          批量确认
        </el-button>
        <el-button size="small" type="primary" :loading="batchBusy" @click="openBatch('handle', '批量处置')">
          批量处置
        </el-button>
        <el-tooltip :disabled="user.isAdmin" content="批量标记误报仅管理员可操作" placement="top">
          <span>
            <el-button size="small" type="warning" plain :disabled="!user.isAdmin" :loading="batchBusy"
                       @click="openBatch('false-alarm', '批量标记误报')">
              批量误报
            </el-button>
          </span>
        </el-tooltip>
        <el-tooltip :disabled="user.isAdmin" content="批量复原仅管理员可操作" placement="top">
          <span>
            <el-button size="small" :disabled="!user.isAdmin" :loading="batchBusy"
                       @click="confirmBatch('restore', '批量复原')">
              批量复原
            </el-button>
          </span>
        </el-tooltip>
        <el-button size="small" link @click="clearSelection">清空选择</el-button>
        <span class="batch-hint">逐条执行：状态不符或已被他人处理的会单独列出，不影响其余记录</span>
      </div>

      <el-table
        ref="tableRef"
        v-loading="loading"
        :data="rows"
        size="small"
        max-height="calc(100vh - 430px)"
        border
        stripe
        row-key="id"
        @selection-change="onSelectionChange"
      >
        <!-- 不加 reserve-selection：翻页后若还留着上一页的勾选，
             用户很容易在不知情的情况下把看不见的记录一起处置掉 -->
        <el-table-column type="selection" width="42" align="center" />
        <el-table-column label="级别" width="86" align="center">
          <template #default="{ row }">
            <span class="lv" :class="levelClass(row.level)">{{ levelText(row.level) }}</span>
          </template>
        </el-table-column>

        <el-table-column label="设备" min-width="190">
          <template #default="{ row }">
            <div class="cell-name">
              <strong>{{ row.deviceName }}</strong>
              <span class="mono">{{ row.deviceNo }}</span>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="触发指标" width="164">
          <template #default="{ row }">
            <!-- 展示「实际值 vs 阈值」：只给一个 0.02 看不出为什么报警，
                 运维第一反应都是「按这个阈值算到底超没超」 -->
            <div class="metric-cell">
              <span class="m-label">{{ metricLabel(row.metricKey) }}</span>
              <span class="m-val">{{ metricText(row.metricKey, row.metricValue) }}</span>
              <span v-if="row.threshold != null" class="m-th">
                阈值 {{ metricText(row.metricKey, row.threshold) }}
              </span>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="规则" width="140" show-overflow-tooltip>
          <template #default="{ row }">{{ row.ruleName || '—' }}</template>
        </el-table-column>

        <el-table-column prop="occurTime" label="发生时间" width="150" />

        <el-table-column label="持续" width="92" align="center">
          <template #default="{ row }">
            <span :class="{ muted: row.status === 2 || row.status === 3 }">
              {{ durationText(row.durationMinutes) }}
            </span>
          </template>
        </el-table-column>

        <el-table-column label="状态" width="88" align="center">
          <template #default="{ row }">
            <span class="badge" :class="statusClass(row.status)">
              <i />{{ statusText(row.status) }}
            </span>
          </template>
        </el-table-column>

        <el-table-column label="处置人" width="84">
          <template #default="{ row }">{{ row.handlerName || '—' }}</template>
        </el-table-column>

        <el-table-column label="操作" width="188" fixed="right" align="center">
          <template #default="{ row }">
            <template v-if="!isClosed(row.status)">
              <el-button v-if="row.status === 0" link type="primary" size="small" @click="onConfirm(row)">
                确认
              </el-button>
              <el-button link type="primary" size="small" @click="openHandle(row)">处置</el-button>
              <!-- 误报会进统计口径、影响阈值调整，只给管理员；非管理员置灰并说明原因 -->
              <el-tooltip :disabled="user.isAdmin" content="标记误报仅管理员可操作" placement="top">
                <span>
                  <el-button
                    link
                    type="warning"
                    size="small"
                    :disabled="!user.isAdmin"
                    @click="openFalse(row)"
                  >
                    误报
                  </el-button>
                </span>
              </el-tooltip>
            </template>
            <!-- 复原是终态回退，只给管理员，且需要二次确认 -->
            <el-button
              v-if="user.isAdmin && isClosed(row.status)"
              link
              type="info"
              size="small"
              @click="onRestore(row)"
            >复原</el-button>
            <el-button link size="small" @click="openDetail(row)">详情</el-button>
          </template>
        </el-table-column>

        <template #empty>
          <div class="empty">
            <el-icon><CircleCheck /></el-icon>
            <span>{{ query.onlyOpen ? '没有未闭环告警，当前很干净' : '没有符合条件的告警' }}</span>
          </div>
        </template>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="query.pageNum"
          v-model:page-size="query.pageSize"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next, jumper"
          background
          @current-change="loadList"
          @size-change="search"
        />
      </div>
    </section>

    <!-- 详情抽屉：把「发生 → 确认 → 处置」这条时间线摆出来，
         比堆一堆字段更容易看懂一条告警的来龙去脉 -->
    <el-drawer v-model="detailVisible" title="告警详情" size="420px">
      <template v-if="detail">
        <div class="d-head">
          <span class="lv" :class="levelClass(detail.level)">{{ levelText(detail.level) }}</span>
          <strong>{{ detail.deviceName }}</strong>
        </div>
        <p class="d-addr">{{ detail.deviceAddress || '—' }}</p>

        <div class="d-metric">
          <div>
            <em>{{ metricLabel(detail.metricKey) }}</em>
            <strong>{{ metricText(detail.metricKey, detail.metricValue) }}</strong>
          </div>
          <div>
            <em>触发阈值</em>
            <strong>{{ detail.threshold == null ? '—' : metricText(detail.metricKey, detail.threshold) }}</strong>
          </div>
          <div>
            <em>持续时长</em>
            <strong>{{ durationText(detail.durationMinutes) }}</strong>
          </div>
        </div>

        <el-timeline class="d-line">
          <el-timeline-item :timestamp="detail.occurTime" type="danger" placement="top">
            <b>告警发生</b>
            <p>{{ metricLabel(detail.metricKey) }}达到 {{ metricText(detail.metricKey, detail.metricValue) }}，
               触发规则「{{ detail.ruleName || '未关联规则' }}」</p>
          </el-timeline-item>
          <el-timeline-item
            v-if="detail.confirmTime"
            :timestamp="detail.confirmTime"
            type="warning"
            placement="top"
          >
            <b>已确认</b>
            <p>{{ detail.handlerName || '—' }} 认领该告警，进入处置中</p>
          </el-timeline-item>
          <el-timeline-item
            v-if="detail.handleTime"
            :timestamp="detail.handleTime"
            :type="detail.status === 3 ? 'info' : 'success'"
            placement="top"
          >
            <b>{{ detail.status === 3 ? '标记误报' : '处置完成' }}</b>
            <p>{{ detail.handleRemark || '未填写说明' }}（{{ detail.handlerName || '—' }}）</p>
          </el-timeline-item>
          <el-timeline-item v-if="!isClosed(detail.status)" timestamp="进行中" type="primary" placement="top">
            <b>尚未闭环</b>
            <p>已持续 {{ durationText(detail.durationMinutes) }}</p>
          </el-timeline-item>
        </el-timeline>

        <div class="d-extra">
          <p><em>告警编号</em>{{ detail.id }}</p>
          <p><em>设备编号</em>{{ detail.deviceNo }}</p>
          <p><em>设备类型</em>{{ detail.typeName || '—' }}</p>
          <p><em>当前状态</em>{{ statusText(detail.status) }}</p>
        </div>
      </template>
    </el-drawer>

    <!-- 处置 / 误报共用一个弹窗：两者结构一样，只差标题、必填校验与接口 -->
    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="520px" destroy-on-close>
      <p class="dlg-tip">{{ dialogTip }}</p>

      <div class="chips">
        <span
          v-for="r in quickReasons"
          :key="r"
          class="chip"
          :class="{ active: remark === r }"
          @click="remark = r"
        >{{ r }}</span>
      </div>

      <el-input
        v-model="remark"
        type="textarea"
        :rows="4"
        maxlength="500"
        show-word-limit
        placeholder="请填写具体处置动作，例如：现场检查回水阀半关闭，已完全开启并复测压力 0.32 MPa"
      />

      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submit">提交</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, h, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Bell, CircleCheck, Clock, Refresh, RefreshLeft, Search, Timer, Warning
} from '@element-plus/icons-vue'
import {
  batchAlarms, confirmAlarm, fetchAlarm, fetchAlarmPage, fetchAlarmStats,
  handleAlarm, markAlarmFalse, restoreAlarm
} from '@/api/alarm'
import { metricLabel, metricText } from '@/utils/metrics'
import { useUserStore } from '@/stores/user'

const user = useUserStore()
const route = useRoute()

/* ---------------- 字典 ---------------- */

/**
 * 等级与状态的文案/配色集中定义。
 *
 * <p>不散落在模板里：状态机以后要加「挂起」时，只改这一处。
 */
const LEVELS = {
  1: { text: '提示', cls: 'lv-1' },
  2: { text: '一般', cls: 'lv-2' },
  3: { text: '严重', cls: 'lv-3' },
  4: { text: '紧急', cls: 'lv-4' }
}

const STATUSES = {
  0: { text: '待处理', cls: 'st-pending' },
  1: { text: '处置中', cls: 'st-processing' },
  2: { text: '已处置', cls: 'st-handled' },
  3: { text: '误报', cls: 'st-false' }
}

/* ---------------- 状态 ---------------- */

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const stats = ref({})

const query = reactive({
  pageNum: 1,
  pageSize: 10,
  keyword: '',
  level: null,
  status: null,
  onlyOpen: false,
  range: null
})

const detailVisible = ref(false)
const detail = ref(null)

const dialogVisible = ref(false)
const dialogMode = ref('handle')
const active = ref(null)
const remark = ref('')
const submitting = ref(false)

/* 批量：选中行、请求进行中标记、弹窗当前是否处于批量模式 */
const tableRef = ref(null)
const selected = ref([])
const batchBusy = ref(false)
const batchAction = ref(null)
const batchLabel = ref('')

/* ---------------- 计算属性 ---------------- */

const openCount = computed(() => (stats.value.pending || 0) + (stats.value.processing || 0))

const statCards = computed(() => [
  { key: 'pending', label: '待处理', value: stats.value.pending || 0, hint: '还没人认领', tone: 'tone-danger', icon: Bell },
  { key: 'processing', label: '处置中', value: stats.value.processing || 0, hint: '已确认待闭环', tone: 'tone-warn', icon: Clock },
  { key: 'today', label: '今日新增', value: stats.value.todayNew || 0, hint: '今天产生的告警', tone: 'tone-brand', icon: Warning },
  { key: 'severe', label: '严重未闭环', value: stats.value.severeOpen || 0, hint: '严重及以上且未处置', tone: 'tone-danger', icon: Warning },
  { key: 'device', label: '涉及设备', value: stats.value.openDevice || 0, hint: '存在未闭环告警的设备', tone: 'tone-plain', icon: Timer },
  { key: 'avg', label: '平均处置时长', value: durationText(stats.value.avgHandleMinutes), hint: '仅统计已闭环样本', tone: 'tone-ok', icon: CircleCheck }
])

const dialogTitle = computed(() =>
  batchAction.value
    ? batchLabel.value
    : (dialogMode.value === 'handle' ? '处置告警' : '标记误报'))

const dialogTip = computed(() => {
  if (batchAction.value) {
    const n = selected.value.length
    return batchAction.value === 'handle'
      ? `将对已选的 ${n} 条告警执行处置，同一份说明写入每条的处置记录；已闭环或状态冲突的会自动跳过。`
      : `将对已选的 ${n} 条告警标记误报，计入误报统计；已闭环或状态冲突的会自动跳过。`
  }
  return dialogMode.value === 'handle'
    ? `确认「${active.value?.deviceName}」的告警已处理完毕？说明会记入处置记录，事后可追溯。`
    : '标记误报后该告警计入误报统计，不再计入处置率。请确认确实是误报。'
})

const quickReasons = computed(() =>
  dialogMode.value === 'handle'
    ? ['现场已复位', '更换电池/模块', '清洗或疏通探头', '调整阀门开度', '已通知厂商到场']
    : ['传感器漂移', '施工误触', '调试数据未清理', '重复上报']
)

/* ---------------- 展示辅助 ---------------- */

function levelText(level) {
  return LEVELS[level]?.text || '—'
}

function levelClass(level) {
  return LEVELS[level]?.cls || ''
}

function statusText(status) {
  return STATUSES[status]?.text || '—'
}

function statusClass(status) {
  return STATUSES[status]?.cls || ''
}

function isClosed(status) {
  return status === 2 || status === 3
}

/**
 * 分钟数转人话。
 *
 * <p>「2841 分钟」没人能一眼换算成多久，所以按天/小时/分钟分段。
 * 不足 1 分钟也要显示成「1 分钟」而不是「0」——刚发生的告警显示 0 分钟会让人以为没数据。
 */
function durationText(minutes) {
  if (minutes == null || minutes === '') {
    return '—'
  }
  const m = Number(minutes)
  if (!Number.isFinite(m)) {
    return '—'
  }
  if (m < 1) {
    return '< 1 分钟'
  }
  if (m < 60) {
    return `${m} 分钟`
  }
  const h = Math.floor(m / 60)
  if (h < 24) {
    return m % 60 ? `${h} 小时 ${m % 60} 分` : `${h} 小时`
  }
  const d = Math.floor(h / 24)
  return h % 24 ? `${d} 天 ${h % 24} 小时` : `${d} 天`
}

/* ---------------- 数据加载 ---------------- */

function buildParams() {
  const p = {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
    // 空字符串要丢掉：后端 LocalDateTime 解析空串会直接 400
    keyword: query.keyword || undefined,
    level: query.level ?? undefined,
    onlyOpen: query.onlyOpen || undefined,
    status: query.onlyOpen ? undefined : query.status ?? undefined
  }
  if (query.range && query.range.length === 2) {
    p.startTime = query.range[0]
    p.endTime = query.range[1]
  }
  return p
}

async function loadList() {
  loading.value = true
  try {
    const data = await fetchAlarmPage(buildParams())
    rows.value = data.records || []
    total.value = data.total || 0
  } catch (e) {
    rows.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

async function loadStats() {
  try {
    stats.value = await fetchAlarmStats()
  } catch (e) {
    // 统计失败不影响列表可用，保持上一次的数值即可
  }
}

function reloadAll() {
  loadList()
  loadStats()
}

function search() {
  query.pageNum = 1
  loadList()
}

function resetQuery() {
  query.keyword = ''
  query.level = null
  query.status = null
  query.onlyOpen = false
  query.range = null
  search()
}

/** 勾了「只看未闭环」就把状态筛选清掉，否则界面上两个条件会互相矛盾 */
function onOnlyOpenChange(val) {
  if (val) {
    query.status = null
  }
  search()
}

/* ---------------- 批量操作 ---------------- */

function onSelectionChange(rows) {
  selected.value = rows
}

function clearSelection() {
  tableRef.value?.clearSelection()
  selected.value = []
}

function selectedIds() {
  return selected.value.map((r) => r.id)
}

/**
 * 展示逐条结果。
 *
 * <p>后端不会因为其中一条失败就整批回滚，所以「成功 17 / 失败 3」是正常结果。
 * 只报一个总数会让用户以为另外 3 条也成功了，必须把失败原因列出来。
 * 用 VNode 拼列表而不是拼 HTML 字符串，避免把后端文案当 HTML 注入。
 */
function showBatchResult(res, label) {
  const failed = (res.items || []).filter((i) => !i.success)
  if (!failed.length) {
    ElMessage.success(`${label}完成：成功 ${res.success} 条`)
    return
  }
  const lines = failed.slice(0, 12).map((i) => h('li', `#${i.id}  ${i.message}`))
  if (failed.length > 12) {
    lines.push(h('li', `… 另有 ${failed.length - 12} 条未成功`))
  }
  ElMessageBox.alert(
    h('div', [
      h('p', { style: 'margin:0 0 8px' },
        `${label}完成：成功 ${res.success} 条，失败 ${res.failed} 条。未成功的记录保持原状态，可刷新后重试。`),
      h('ul', { style: 'margin:0;padding-left:18px;max-height:220px;overflow:auto' }, lines)
    ]),
    '批量处理结果',
    { confirmButtonText: '知道了', type: 'warning' }
  )
}

async function runBatch(action, label, remarkText) {
  const ids = selectedIds()
  if (!ids.length) {
    ElMessage.warning('请先选择告警')
    return
  }
  batchBusy.value = true
  try {
    const payload = { action, ids }
    if (remarkText) {
      payload.remark = remarkText
    }
    const res = await batchAlarms(payload)
    showBatchResult(res, label)
    reloadAll()
    clearSelection()
  } catch (e) {
    // 拦截器已弹提示（403 越权 / 400 参数 / 409 冲突），刷新对齐状态即可
    reloadAll()
  } finally {
    batchBusy.value = false
  }
}

/** 确认 / 复原：不需要说明，但都要先讲清楚会改动什么再让用户点 */
async function confirmBatch(action, label) {
  const n = selected.value.length
  const extra = action === 'restore'
    ? '复原会把「已处置 / 误报」退回「待处理」，并清空确认时间、处置人与处置说明；尚未闭环的记录会被跳过。'
    : '确认会把「待处理」置为「处置中」，责任人记为当前登录账号；其他状态的记录会被跳过。'
  try {
    await ElMessageBox.confirm(`已选 ${n} 条告警。${extra}`, label, {
      type: action === 'restore' ? 'warning' : 'info',
      confirmButtonText: '确定执行',
      cancelButtonText: '取消'
    })
  } catch (e) {
    return
  }
  await runBatch(action, label)
}

/** 处置 / 误报：复用单条弹窗收一份统一说明，再提交给批量接口 */
function openBatch(action, label) {
  batchAction.value = action
  batchLabel.value = label
  remark.value = ''
  dialogVisible.value = true
}

/* ---------------- 单条操作 ---------------- */

async function onConfirm(row) {
  try {
    await ElMessageBox.confirm(
      `确认「${row.deviceName}」的这条告警？确认后进入处置中，责任人记为当前登录账号。`,
      '确认告警',
      { type: 'warning', confirmButtonText: '确认', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  try {
    await confirmAlarm(row.id)
    ElMessage.success('已确认')
    reloadAll()
  } catch (e) {
    // 拦截器已弹出提示（含「已被他人处置」这类 409 文案），这里只需刷新到最新状态
    reloadAll()
  }
}

function openHandle(row) {
  batchAction.value = null
  active.value = row
  dialogMode.value = 'handle'
  remark.value = ''
  dialogVisible.value = true
}

function openFalse(row) {
  batchAction.value = null
  active.value = row
  dialogMode.value = 'false'
  remark.value = ''
  dialogVisible.value = true
}

async function submit() {
  const text = remark.value.trim()
  if (!text) {
    ElMessage.warning('请填写说明')
    return
  }
  submitting.value = true
  try {
    if (batchAction.value) {
      await runBatch(batchAction.value, batchLabel.value, text)
      dialogVisible.value = false
      batchAction.value = null
    } else if (dialogMode.value === 'handle') {
      await handleAlarm(active.value.id, text)
      ElMessage.success('处置完成')
      dialogVisible.value = false
      reloadAll()
    } else {
      await markAlarmFalse(active.value.id, text)
      ElMessage.success('已标记为误报')
      dialogVisible.value = false
      reloadAll()
    }
  } catch (e) {
    // 409 说明别人抢先改了状态，刷新即可对齐
    reloadAll()
  } finally {
    submitting.value = false
  }
}

/** 单条复原：终态回退，管理员专属，二次确认后调用后端同一份 restore 逻辑 */
async function onRestore(row) {
  try {
    await ElMessageBox.confirm(
      `复原「${row.deviceName}」的这条告警？将退回「待处理」，并清空确认时间、处置人与处置说明。`,
      '复原告警',
      { type: 'warning', confirmButtonText: '确定复原', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  try {
    await restoreAlarm(row.id)
    ElMessage.success('已复原为待处理')
    reloadAll()
  } catch (e) {
    reloadAll()
  }
}

async function openDetail(row) {
  detailVisible.value = true
  // 列表行本身就有完整字段，先用它渲染；但列表可能是几十秒前的数据，
  // 详情必须再读一次最新的。只有 id 的调用方（深链）就直接等接口。
  detail.value = row?.deviceName ? row : null
  try {
    detail.value = await fetchAlarm(row.id)
  } catch (e) {
    // 接口失败时保留列表行兜底，不让抽屉空着
  }
}

onMounted(async () => {
  // 从监测详情跳过来时带着设备编号，直接作为关键字过滤，
  // 否则用户点「查看该设备全部告警」还得自己再输入一遍
  if (route.query.keyword) {
    query.keyword = String(route.query.keyword)
  }
  await reloadAll()
  // 支持 /alarms?id=18 直达某条告警：设备详情、通知消息里的链接都靠它跳过来，
  // 否则用户点开链接只能落到列表首屏，还得自己翻页找
  const id = Number(route.query.id)
  if (id) {
    openDetail({ id })
  }
})
</script>

<style scoped>
.alarm-page {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.sub b {
  color: var(--ink-900);
  font-weight: 600;
}

.sub b.hot {
  color: var(--danger);
}

/* ---------------- 统计卡 ---------------- */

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

.stat.tone-danger {
  border-top-color: var(--danger);
}

.stat.tone-warn {
  border-top-color: var(--warn);
}

.stat.tone-brand {
  border-top-color: var(--brand-500);
}

.stat.tone-ok {
  border-top-color: var(--ok);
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

/* ---------------- 列表 ---------------- */

.list-panel {
  display: flex;
  flex-direction: column;
  padding: 14px 16px 12px;
}

.filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}

.f-key {
  width: 220px;
}

.f-sel {
  width: 132px;
}

.f-range {
  width: 340px !important;
}

/* 批量操作栏：只在勾选后出现，用浅蓝底和筛选区区分开 */
.batch-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
  padding: 9px 12px;
  border: 1px solid #c2d4ff;
  border-radius: 8px;
  background: linear-gradient(90deg, #f2f6ff, #fbfcff);
}

.batch-count {
  font-size: 12.5px;
  color: var(--ink-700);
  margin-right: 4px;
}

.batch-count b {
  color: var(--brand-600);
  font-size: 16px;
  margin: 0 2px;
}

.batch-hint {
  margin-left: auto;
  font-size: 11.5px;
  color: var(--ink-300);
}

.cell-name {
  display: flex;
  flex-direction: column;
  line-height: 1.5;
}

.cell-name strong {
  font-weight: 500;
  color: var(--ink-900);
}

.mono {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 11.5px;
  color: var(--ink-300);
}

.metric-cell {
  display: flex;
  flex-direction: column;
  line-height: 1.45;
}

.m-label {
  font-size: 11.5px;
  color: var(--ink-500);
}

.m-val {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 13px;
  color: var(--ink-900);
}

.m-th {
  font-size: 11px;
  color: var(--ink-300);
}

/* 等级色：越严重越深，且不依赖 el-tag 的 info 灰，
   表格里 10 行扫下来要能一眼分出「哪条是紧急」 */
.lv {
  display: inline-block;
  min-width: 44px;
  padding: 1px 8px;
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

.muted {
  color: var(--ink-300);
}

.pager {
  margin-top: 12px;
  display: flex;
  justify-content: flex-end;
}

.empty {
  display: grid;
  place-items: center;
  gap: 6px;
  padding: 24px 0;
  color: var(--ink-300);
}

.empty .el-icon {
  font-size: 26px;
  color: var(--ok);
}

/* ---------------- 详情抽屉 ---------------- */

.d-head {
  display: flex;
  align-items: center;
  gap: 10px;
}

.d-head strong {
  font-size: 15px;
}

.d-addr {
  margin: 6px 0 14px;
  font-size: 12.5px;
  color: var(--ink-500);
  line-height: 1.7;
}

.d-metric {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
  padding: 12px;
  border-radius: 10px;
  background: #f7f9fd;
  margin-bottom: 16px;
}

.d-metric em {
  display: block;
  font-style: normal;
  font-size: 11.5px;
  color: var(--ink-300);
  margin-bottom: 3px;
}

.d-metric strong {
  font-size: 15px;
  color: var(--ink-900);
}

.d-line {
  padding-left: 2px;
}

.d-line b {
  font-size: 13px;
}

.d-line p {
  margin: 3px 0 0;
  font-size: 12px;
  color: var(--ink-500);
  line-height: 1.7;
}

.d-extra {
  margin-top: 8px;
  padding-top: 12px;
  border-top: 1px solid var(--line);
}

.d-extra p {
  display: flex;
  gap: 10px;
  margin: 0 0 6px;
  font-size: 12.5px;
  color: var(--ink-700);
}

.d-extra em {
  font-style: normal;
  width: 64px;
  color: var(--ink-300);
  flex: none;
}

/* ---------------- 处置弹窗 ---------------- */

.dlg-tip {
  margin: 0 0 12px;
  font-size: 12.5px;
  color: var(--ink-500);
  line-height: 1.8;
}

.chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 10px;
}

.chip {
  padding: 2px 10px;
  border-radius: 14px;
  border: 1px solid var(--line);
  font-size: 12px;
  color: var(--ink-500);
  cursor: pointer;
  transition: all 0.15s ease;
}

.chip:hover {
  border-color: var(--brand-400);
  color: var(--brand-600);
}

.chip.active {
  border-color: var(--brand-600);
  background: var(--brand-50);
  color: var(--brand-600);
}

@media (max-width: 1400px) {
  .stats {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 900px) {
  .stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .f-range {
    width: 100% !important;
  }
}
</style>
