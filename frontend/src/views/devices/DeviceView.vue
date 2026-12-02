<template>
  <div class="dev-page">
    <div class="page-head">
      <div>
        <h2>设备管理</h2>
        <p class="sub">设备台账、类型与行业/区域分组；共 {{ stats.total || 0 }} 台设备</p>
      </div>
      <div class="head-right">
        <el-button :icon="Refresh" circle :loading="loading" @click="reloadAll" />
      </div>
    </div>

    <!-- 8 个统计卡 -->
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

    <div class="body">
      <!-- 左侧分组树 -->
      <aside class="tree-panel">
        <div class="tree-head">
          <el-radio-group v-model="treeTab" size="small" @change="loadTrees">
            <el-radio-button :value="1">行业分组</el-radio-button>
            <el-radio-button :value="2">区域分组</el-radio-button>
          </el-radio-group>
        </div>

        <button class="all-node" :class="{ active: !query.groupId }" @click="selectAll">
          <el-icon><Grid /></el-icon>
          <span>全部设备</span>
          <em class="num">{{ stats.total || 0 }}</em>
        </button>

        <el-tree
          :key="treeTab"
          :data="currentTree"
          :props="{ label: 'groupName', children: 'children' }"
          node-key="id"
          highlight-current
          default-expand-all
          :expand-on-click-node="false"
          @node-click="onGroupClick"
        >
          <template #default="{ data }">
            <span class="tree-node">
              <span class="name">{{ data.groupName }}</span>
              <em class="num">{{ data.deviceCount }}</em>
            </span>
          </template>
        </el-tree>

        <div class="tree-foot">
          <el-button link type="primary" @click="emitGroupNotOpen">分组维护</el-button>
        </div>
      </aside>

      <!-- 右侧列表 -->
      <section class="list-panel panel">
        <div class="toolbar">
          <!-- 写操作仅管理员可见；读操作（导出、位置分享）对所有已登录用户开放 -->
          <el-button v-if="user.isAdmin" type="primary" :icon="Plus" @click="openCreate">新增设备</el-button>
          <el-button :icon="Download" :loading="exporting" @click="onExport">导出</el-button>
          <el-button v-if="user.isAdmin" :icon="Delete" :disabled="!selection.length" @click="onBatchDelete">
            批量删除{{ selection.length ? `（${selection.length}）` : '' }}
          </el-button>
          <el-button v-if="user.isAdmin" :icon="Files" @click="typeDialog = true">类型管理</el-button>
          <el-button :icon="Share" :disabled="!selection.length" @click="onShare">位置分享</el-button>
          <span v-if="!user.isAdmin" class="perm-hint">当前为运维账号，仅可查看与导出</span>
        </div>

        <div class="filters">
          <el-input
            v-model="query.keyword"
            placeholder="搜索设备名称 / 编号 / 地址"
            clearable
            :prefix-icon="Search"
            class="f-key"
            @keyup.enter="search"
            @clear="search"
          />
          <el-select v-model="query.typeId" placeholder="全部类型" clearable class="f-sel" @change="search">
            <el-option v-for="t in types" :key="t.id" :label="t.typeName" :value="t.id" />
          </el-select>
          <el-select v-model="query.status" placeholder="全部状态" clearable class="f-sel" @change="search">
            <el-option label="在线" :value="1" />
            <el-option label="离线" :value="0" />
            <el-option label="禁用" :value="2" />
          </el-select>
          <el-select v-model="query.armStatus" placeholder="布防状态" clearable class="f-sel" @change="search">
            <el-option label="布防" :value="1" />
            <el-option label="撤防" :value="0" />
          </el-select>
          <el-button type="primary" plain :icon="Search" @click="search">查询</el-button>
          <el-button :icon="RefreshLeft" @click="resetQuery">重置</el-button>
        </div>

        <el-table
          v-loading="loading"
          :data="rows"
          size="small"
          height="calc(100vh - 470px)"
          border
          stripe
          row-key="id"
          @selection-change="onSelectionChange"
        >
          <el-table-column type="selection" width="42" />
          <el-table-column label="设备名称" min-width="158">
            <template #default="{ row }">
              <div class="cell-name">
                <strong>{{ row.deviceName }}</strong>
                <span class="mono">{{ row.deviceNo }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="typeName" label="类型" width="92" show-overflow-tooltip />
          <el-table-column label="分组" width="88" show-overflow-tooltip>
            <template #default="{ row }">
              {{ row.groupName || '—' }}
            </template>
          </el-table-column>
          <el-table-column label="状态" width="74" align="center">
            <template #default="{ row }">
              <!-- 用带圆点的徽标而不是 el-tag：info 类型的 tag 是灰底灰字，
                   表格里 10 行扫下来几乎看不出「离线」，而离线恰恰是运维最该先看到的 -->
              <span class="badge" :class="statusClass(row.status)">
                <i />{{ statusText(row.status) }}
              </span>
            </template>
          </el-table-column>
          <!--
            布防与特校准合并成一列「周期/校准」：
            两者都是布尔标记，分两列会把表格挤到必须横向滚动的程度，
            而横向滚动恰恰会让右侧的「监测项」「最后上报」看不见。
          -->
          <el-table-column label="周期 / 校准" width="118" align="center">
            <template #default="{ row }">
              <span class="flags">
                <span :class="row.armStatus === 1 ? 'ok' : 'muted'">
                  {{ row.armStatus === 1 ? '布防' : '撤防' }}
                </span>
                <el-tag v-if="row.calibrateFlag === 1" type="warning" size="small" effect="plain">需校准</el-tag>
              </span>
            </template>
          </el-table-column>
          <el-table-column label="监测项" min-width="150">
            <template #default="{ row }">
              <el-tooltip
                v-if="metricEntries(row).length"
                :content="metricTooltip(row)"
                placement="top"
                :show-after="200"
              >
                <span class="metric-line">{{ metricInline(row) }}</span>
              </el-tooltip>
              <span v-else class="muted">未上报</span>
            </template>
          </el-table-column>
          <el-table-column label="最后上报" width="104">
            <template #default="{ row }">
              <span :title="row.lastReportAt || ''">{{ relativeTime(row.lastReportAt) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="146" fixed="right">
            <template #default="{ row }">
              <template v-if="user.isAdmin">
                <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
                <el-button link type="primary" @click="openReplace(row)">替换</el-button>
                <el-button link type="danger" @click="onDelete(row)">删除</el-button>
              </template>
              <el-button v-else link type="primary" @click="openDetail(row)">查看</el-button>
            </template>
          </el-table-column>

          <template #empty>
            <div class="empty">
              <el-icon><Box /></el-icon>
              <p>没有符合条件的设备</p>
            </div>
          </template>
        </el-table>

        <div class="pager">
          <el-pagination
            v-model:current-page="query.pageNum"
            v-model:page-size="query.pageSize"
            :total="total"
            :page-sizes="[10, 20, 50, 100]"
            layout="total, sizes, prev, pager, next, jumper"
            background
            @current-change="loadPage"
            @size-change="search"
          />
        </div>
      </section>
    </div>

    <!-- 新增 / 编辑 -->
    <DeviceFormDialog
      v-model="formDialog"
      :device="editing"
      :types="types"
      :vendors="vendors"
      :group-tree="formGroupTree"
      @saved="reloadAll"
    />

    <!-- 类型管理 -->
    <DeviceTypeDialog v-model="typeDialog" @changed="loadTypes" />

    <!-- 设备替换 -->
    <el-dialog v-model="replaceDialog" title="设备替换" width="460px">
      <p class="replace-tip">
        用于现场更换物理表：新编号会写回原记录，<b>历史数据按 device_id 关联，不受影响</b>。
      </p>
      <el-form label-width="88px">
        <el-form-item label="原编号">
          <el-input :model-value="replacing?.deviceNo" disabled />
        </el-form-item>
        <el-form-item label="新编号">
          <el-input v-model="replaceForm.newDeviceNo" placeholder="如 SAE_00991_CH1" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="replaceForm.remark" placeholder="如 表计损坏更换" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="replaceDialog = false">取消</el-button>
        <el-button type="primary" :loading="replacingBusy" @click="submitReplace">确认替换</el-button>
      </template>
    </el-dialog>

    <!-- 位置分享 -->
    <el-dialog v-model="shareDialog" title="位置分享" width="520px">
      <template v-if="shareTarget">
        <p class="share-title">{{ shareTarget.deviceName }} <span class="mono">{{ shareTarget.deviceNo }}</span></p>
        <el-input :model-value="shareLink" readonly>
          <template #append>
            <el-button @click="copyShare">复制</el-button>
          </template>
        </el-input>
        <p class="share-hint">
          坐标 {{ shareTarget.longitude }}, {{ shareTarget.latitude }}（WGS84）。
          外勤人员打开链接可直接在设备地图上定位到该设备。
        </p>
      </template>
    </el-dialog>

  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Box,
  Delete,
  Download,
  Files,
  Grid,
  Plus,
  Refresh,
  RefreshLeft,
  Search,
  Share
} from '@element-plus/icons-vue'
import {
  batchDeleteDevices,
  deleteDevice,
  exportDevices,
  fetchDevicePage,
  fetchDeviceStats,
  fetchDeviceTypes,
  fetchGroupTree,
  fetchVendors,
  replaceDevice
} from '@/api/device'
import { metricEntries as metricEntriesOf } from '@/utils/metrics'
import { useUserStore } from '@/stores/user'
import DeviceFormDialog from './DeviceFormDialog.vue'
import DeviceTypeDialog from './DeviceTypeDialog.vue'

/* ---------------- 状态 ---------------- */

const user = useUserStore()
const router = useRouter()
const stats = ref({})
const types = ref([])
const vendors = ref([])
const industryTree = ref([])
const areaTree = ref([])
const treeTab = ref(1)

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const selection = ref([])
const exporting = ref(false)

const query = reactive({
  pageNum: 1,
  pageSize: 10,
  keyword: '',
  typeId: null,
  status: null,
  armStatus: null,
  groupId: null
})

const formDialog = ref(false)
const editing = ref(null)
const typeDialog = ref(false)

const replaceDialog = ref(false)
const replacing = ref(null)
const replacingBusy = ref(false)
const replaceForm = reactive({ newDeviceNo: '', remark: '' })

const shareDialog = ref(false)
const shareTarget = ref(null)
const shareLink = ref('')

/* ---------------- 计算属性 ---------------- */

const currentTree = computed(() => (treeTab.value === 1 ? industryTree.value : areaTree.value))

/**
 * 表单里的分组选择：把两种维度合并成一棵树，用字符串 id 做「维度节点」，
 * 避免和真实分组的数字 id 撞车。
 */
const formGroupTree = computed(() => [
  { id: 'dim-industry', groupName: '行业分组', children: industryTree.value },
  { id: 'dim-area', groupName: '区域分组', children: areaTree.value }
])

const statCards = computed(() => [
  { key: 'total', label: '设备总数', value: stats.value.total ?? 0, hint: '已录入台账', tone: 'brand', icon: 'Cpu' },
  {
    key: 'online',
    label: '在线设备',
    value: stats.value.online ?? 0,
    hint: `在线率 ${((stats.value.onlineRate ?? 0) * 100).toFixed(1)}%`,
    tone: 'ok',
    icon: 'CircleCheckFilled'
  },
  { key: 'offline', label: '离线设备', value: stats.value.offline ?? 0, hint: '超过心跳周期未上报', tone: 'muted', icon: 'WarningFilled' },
  { key: 'disabled', label: '禁用设备', value: stats.value.disabled ?? 0, hint: '人工停用，不参与统计', tone: 'muted', icon: 'RemoveFilled' },
  { key: 'alarmDevice', label: '告警设备', value: stats.value.alarmDevice ?? 0, hint: '存在未处置告警', tone: 'danger', icon: 'BellFilled' },
  { key: 'needCalibrate', label: '待校准', value: stats.value.needCalibrate ?? 0, hint: '计量到期或标记异常', tone: 'warn', icon: 'SetUp' },
  { key: 'todayAdded', label: '今日新增', value: stats.value.todayAdded ?? 0, hint: '当天录入台账', tone: 'brand', icon: 'Plus' },
  { key: 'active24h', label: '24h 有上报', value: stats.value.active24h ?? 0, hint: '近一天内活跃过', tone: 'ok', icon: 'DataLine' }
])

/* ---------------- 加载 ---------------- */

async function loadPage() {
  loading.value = true
  try {
    const data = await fetchDevicePage(query)
    rows.value = data.records || []
    total.value = data.total || 0
  } catch (e) {
    ElMessage.error(e.message || '设备列表加载失败')
  } finally {
    loading.value = false
  }
}

async function loadStats() {
  try {
    stats.value = await fetchDeviceStats()
  } catch (e) {
    // 统计失败不影响列表，给个提示即可
    ElMessage.warning(e.message || '统计信息加载失败')
  }
}

async function loadTypes() {
  try {
    types.value = await fetchDeviceTypes()
  } catch (e) {
    ElMessage.error(e.message || '设备类型加载失败')
  }
}

async function loadTrees() {
  try {
    const [industry, area] = await Promise.all([fetchGroupTree(1), fetchGroupTree(2)])
    industryTree.value = industry
    areaTree.value = area
  } catch (e) {
    ElMessage.error(e.message || '分组加载失败')
  }
}

async function loadVendors() {
  try {
    vendors.value = await fetchVendors()
  } catch (e) {
    vendors.value = []
  }
}

function reloadAll() {
  loadPage()
  loadStats()
}

onMounted(async () => {
  await Promise.all([loadTypes(), loadTrees(), loadVendors()])
  await Promise.all([loadPage(), loadStats()])
})

/* ---------------- 交互 ---------------- */

function search() {
  query.pageNum = 1
  loadPage()
}

function resetQuery() {
  Object.assign(query, {
    pageNum: 1,
    keyword: '',
    typeId: null,
    status: null,
    armStatus: null,
    groupId: null
  })
  loadPage()
}

function onGroupClick(node) {
  query.groupId = node.id
  search()
}

function selectAll() {
  query.groupId = null
  search()
}

function onSelectionChange(list) {
  selection.value = list
}

function openCreate() {
  editing.value = null
  formDialog.value = true
}

/**
 * 非管理员点「查看」：跳到该设备的监测详情。
 *
 * <p>运维没有台账写权限，但「看一眼这台表现在什么状态、曲线什么样」是他最常做的事，
 * 所以行操作栏不给空白，改成直达监测详情——比把按钮全灰掉有用。
 */
function openDetail(row) {
  router.push({ path: '/monitor', query: { deviceId: row.id } })
}

function openEdit(row) {
  editing.value = row
  formDialog.value = true
}

async function onDelete(row) {
  try {
    await ElMessageBox.confirm(
      `确认删除设备「${row.deviceName}」（${row.deviceNo}）？删除为逻辑删除，历史数据保留。`,
      '删除确认',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  try {
    await deleteDevice(row.id)
    ElMessage.success('已删除')
    reloadAll()
  } catch (e) {
    ElMessage.error(e.message || '删除失败')
  }
}

async function onBatchDelete() {
  if (!selection.value.length) {
    return
  }
  try {
    await ElMessageBox.confirm(
      `确认删除选中的 ${selection.value.length} 台设备？`,
      '批量删除',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  try {
    const count = await batchDeleteDevices(selection.value.map((r) => r.id))
    ElMessage.success(`已删除 ${count} 台设备`)
    reloadAll()
  } catch (e) {
    ElMessage.error(e.message || '批量删除失败')
  }
}

function openReplace(row) {
  replacing.value = row
  replaceForm.newDeviceNo = ''
  replaceForm.remark = ''
  replaceDialog.value = true
}

async function submitReplace() {
  if (!replaceForm.newDeviceNo.trim()) {
    ElMessage.warning('请填写新编号')
    return
  }
  replacingBusy.value = true
  try {
    await replaceDevice(replacing.value.id, { ...replaceForm })
    ElMessage.success('替换成功')
    replaceDialog.value = false
    reloadAll()
  } catch (e) {
    ElMessage.error(e.message || '替换失败')
  } finally {
    replacingBusy.value = false
  }
}

async function onExport() {
  exporting.value = true
  try {
    await exportDevices(query)
    ElMessage.success('导出完成')
  } catch (e) {
    ElMessage.error(e.message || '导出失败')
  } finally {
    exporting.value = false
  }
}

function onShare() {
  if (!selection.value.length) {
    return
  }
  shareTarget.value = selection.value[0]
  shareLink.value = `${window.location.origin}/map?deviceId=${shareTarget.value.id}`
  shareDialog.value = true
}

async function copyShare() {
  try {
    await navigator.clipboard.writeText(shareLink.value)
    ElMessage.success('链接已复制')
  } catch (e) {
    // 非 https 或浏览器拒绝剪贴板权限时的兜底
    ElMessage.warning('复制失败，请手动选中链接复制')
  }
}

function emitGroupNotOpen() {
  ElMessage.info('分组的增删改由「行业分组管理」承载，本期只提供筛选视图')
}

/* ---------------- 展示工具 ---------------- */

function statusText(status) {
  return status === 1 ? '在线' : status === 2 ? '禁用' : '离线'
}

function statusType(status) {
  return status === 1 ? 'success' : status === 2 ? 'danger' : 'info'
}

function statusClass(status) {
  return status === 1 ? 'online' : status === 2 ? 'disabled' : 'offline'
}

/**
 * 指标快照转成可读的标签。最多显示 3 个，其余折叠——
 * 一台设备的物模型可能有十几个字段，全铺在表格里会把行高撑爆。
 *
 * <p>过滤「标志位为 0」的逻辑收敛在 utils/metrics.js，列表、地图气泡、
 * 监测详情共用同一份，避免三处各写一遍、以后改规则漏掉一处。
 */
function metricEntries(row) {
  return metricEntriesOf(row.metrics).slice(0, 3)
}

/** 单行展示：最多 2 个指标，超出省略，完整内容走 tooltip */
function metricInline(row) {
  return metricEntries(row)
    .slice(0, 2)
    .map((m) => `${m.label} ${m.value}`)
    .join(' · ')
}

function metricTooltip(row) {
  const entries = metricEntriesOf(row.metrics)
  return entries.length ? entries.map((m) => `${m.label}：${m.value}`).join('\n') : '未上报'
}

function relativeTime(value) {
  if (!value) {
    return '从未上报'
  }
  // 后端返回 ISO（2026-11-30T08:00:00）时直接交给 Date 解析；
  // 只有 "yyyy-MM-dd HH:mm:ss" 这种格式才需要把 - 换成 /（否则 iOS Safari 得到 Invalid Date）
  const raw = String(value)
  const time = new Date(raw.includes('T') ? raw : raw.replace(/-/g, '/')).getTime()
  if (Number.isNaN(time)) {
    return raw
  }
  const diff = Date.now() - time
  if (diff < 60_000) {
    return '刚刚'
  }
  if (diff < 3_600_000) {
    return `${Math.floor(diff / 60_000)} 分钟前`
  }
  if (diff < 86_400_000) {
    return `${Math.floor(diff / 3_600_000)} 小时前`
  }
  return `${Math.floor(diff / 86_400_000)} 天前`
}
</script>

<style scoped>
.head-right {
  display: flex;
  align-items: center;
  gap: 8px;
}

/* ---------------- 统计卡 ---------------- */

.stats {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 14px;
}

.stat {
  position: relative;
  background: #fff;
  border-radius: var(--radius-md);
  padding: 13px 16px 12px;
  box-shadow: var(--shadow-card);
  overflow: hidden;
}

.stat::after {
  content: '';
  position: absolute;
  left: 0;
  top: 0;
  bottom: 0;
  width: 3px;
  background: var(--accent, var(--brand-500));
}

.stat.brand {
  --accent: #2b6cff;
}

.stat.ok {
  --accent: #12b76a;
}

.stat.warn {
  --accent: #f79009;
}

.stat.danger {
  --accent: #f04438;
}

.stat.muted {
  --accent: #98a2b3;
}

.stat-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  color: var(--ink-500);
  font-size: 12.5px;
}

.stat-top .el-icon {
  font-size: 15px;
  color: var(--accent, var(--brand-500));
  opacity: 0.85;
}

.stat strong {
  display: block;
  margin: 6px 0 2px;
  font-size: 24px;
  font-weight: 600;
  letter-spacing: 0.5px;
  color: var(--ink-900);
  line-height: 1.15;
}

.stat em {
  font-style: normal;
  font-size: 11.5px;
  color: var(--ink-300);
}

/* ---------------- 主体 ---------------- */

.body {
  display: flex;
  gap: 12px;
  align-items: stretch;
}

.tree-panel {
  width: 206px;
  flex: none;
  background: #fff;
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-card);
  padding: 12px 10px;
  display: flex;
  flex-direction: column;
  height: calc(100vh - 430px);
  min-height: 360px;
}

.tree-head {
  margin-bottom: 10px;
}

.all-node {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  height: 34px;
  padding: 0 10px;
  margin-bottom: 6px;
  border: 0;
  border-radius: 8px;
  background: #f4f7fd;
  color: var(--ink-700);
  font-size: 13px;
  cursor: pointer;
}

.all-node.active,
.all-node:hover {
  background: #eef3ff;
  color: var(--brand-600);
}

.all-node span {
  flex: 1;
  text-align: left;
}

.all-node em {
  font-style: normal;
  font-size: 12px;
  color: var(--ink-300);
}

.tree-panel :deep(.el-tree) {
  flex: 1;
  overflow: auto;
  font-size: 13px;
}

.tree-node {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
  padding-right: 6px;
}

.tree-node em {
  font-style: normal;
  font-size: 11.5px;
  color: var(--ink-300);
}

.tree-foot {
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px solid var(--line);
  text-align: center;
}

.list-panel {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  padding: 14px 16px 12px;
}

.toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;
}

.filters {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;
}

.f-key {
  width: 260px;
}

.f-sel {
  width: 140px;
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

.flags {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.metric-line {
  display: block;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 12px;
  color: var(--ink-700);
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

.ok {
  color: #087443;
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
}

/* ---------------- 弹窗内容 ---------------- */

.replace-tip {
  margin: 0 0 14px;
  padding: 9px 12px;
  border-radius: 8px;
  background: #fffbf0;
  border: 1px solid #fde8bf;
  color: #7a5b12;
  font-size: 12.5px;
  line-height: 1.7;
}

.share-title {
  margin: 0 0 10px;
  font-size: 14px;
  font-weight: 600;
}

.share-title .mono {
  margin-left: 8px;
}

.share-hint {
  margin: 10px 0 0;
  font-size: 12px;
  color: var(--ink-500);
  line-height: 1.8;
}

.notice {
  display: flex;
  gap: 12px;
}

.notice > .el-icon {
  font-size: 22px;
  color: var(--brand-600);
  margin-top: 2px;
}

.notice h4 {
  margin: 0 0 8px;
  font-size: 14px;
}

.notice p {
  margin: 0 0 8px;
  font-size: 12.5px;
  color: var(--ink-500);
  line-height: 1.8;
}

@media (max-width: 1280px) {
  .stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 900px) {
  .tree-panel {
    display: none;
  }
}

/* 运维账号的权限说明：不抢眼，但要能看见，否则会以为按钮丢了 */
.perm-hint {
  margin-left: 6px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
