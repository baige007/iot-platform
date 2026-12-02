<template>
  <div class="user-page">
    <div class="page-head">
      <div>
        <h2>用户管理</h2>
        <p class="sub">
          共 {{ rows.length }} 个账号。新用户默认授予 <b>运维人员（OPERATOR）</b> —— 可查看设备、
          处置告警，不能删改设备、标记误报或再建账号。
        </p>
      </div>
      <div class="head-right">
        <el-button :icon="Refresh" circle :loading="loading" @click="loadUsers" />
        <el-button type="primary" :icon="Plus" @click="openCreate">新增用户</el-button>
      </div>
    </div>

    <el-alert
      class="tip"
      type="info"
      :closable="false"
      show-icon
      title="仅系统管理员可见"
      description="本页面的列表与新增接口都要求 ADMIN 角色；口令在浏览器用 SM2 公钥加密后传输，服务端解密后生成随机盐与 SM3 摘要入库，不保存明文。"
    />

    <section class="panel">
      <el-table v-loading="loading" :data="rows" size="small" border stripe row-key="id">
        <el-table-column prop="id" label="ID" width="70" align="center" />
        <el-table-column label="登录账号" min-width="140">
          <template #default="{ row }">
            <strong class="mono">{{ row.username }}</strong>
            <el-tag v-if="row.roles.includes('ADMIN')" size="small" type="danger" effect="plain" class="owner">
              最高权限
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="realName" label="姓名" min-width="110" />
        <el-table-column prop="deptName" label="所属单位" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">{{ row.deptName || '—' }}</template>
        </el-table-column>
        <el-table-column label="角色" min-width="150">
          <template #default="{ row }">
            <el-tag v-for="r in row.roles" :key="r" size="small" :type="ROLES[r]?.type || 'info'" effect="light"
                    class="role-tag">
              {{ ROLES[r]?.text || r }}
            </el-tag>
            <span v-if="!row.roles?.length" class="muted">未分配</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <span class="badge" :class="row.status === 1 ? 'on' : 'off'">
              <i />{{ row.status === 1 ? '启用' : '停用' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="lastLoginAt" label="最后登录" width="160">
          <template #default="{ row }">{{ row.lastLoginAt || '从未登录' }}</template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="160" />
      </el-table>
    </section>

    <!-- 新增用户：口令走 SM2 加密，与登录同一条链路 -->
    <el-dialog v-model="dialogVisible" title="新增用户" width="540px" destroy-on-close @closed="resetForm">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="92px" status-icon>
        <el-form-item label="登录账号" prop="username">
          <el-input v-model="form.username" placeholder="3~32 位，字母 / 数字 / _ . -" autocomplete="off" />
        </el-form-item>
        <el-form-item label="姓名" prop="realName">
          <el-input v-model="form.realName" placeholder="例如：王运维" autocomplete="off" />
        </el-form-item>
        <el-form-item label="所属单位" prop="deptName">
          <el-input v-model="form.deptName" placeholder="选填，例如：兰州新区水务集团" autocomplete="off" />
        </el-form-item>
        <el-form-item label="角色" prop="roleCode">
          <el-select v-model="form.roleCode" style="width: 100%">
            <el-option v-for="(m, k) in ROLES" :key="k" :label="m.text" :value="k" />
          </el-select>
          <div class="role-desc">{{ ROLES[form.roleCode]?.desc }}</div>
          <div v-if="form.roleCode === 'ADMIN'" class="role-warn">
            将创建一个与当前账号同等权限的管理员，可新增用户、标记误报、复原告警、删改设备。请确认确有必要。
          </div>
        </el-form-item>
        <el-form-item label="初始口令" prop="password">
          <el-input v-model="form.password" type="password" show-password placeholder="8~64 位，需含字母和数字"
                    autocomplete="new-password" />
        </el-form-item>
        <el-form-item label="确认口令" prop="confirmPassword">
          <el-input v-model="form.confirmPassword" type="password" show-password placeholder="再输入一次"
                    autocomplete="new-password" />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submit">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { h, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import { createUser, fetchPublicKey, fetchUsers } from '@/api/auth'
import { encrypt } from '@/utils/sm2'

const route = useRoute()
const router = useRouter()

/**
 * 角色字典与后端 sys_role 的 role_code 一一对应。
 *
 * <p>默认 OPERATOR 是「一般管理权限」：读设备、读告警、处置告警、看概览；
 * 不含 device:write / device:delete，也不含误报、复原与用户管理。
 */
const ROLES = {
  OPERATOR: {
    text: '运维人员',
    type: 'primary',
    desc: '默认角色：设备只读、告警可处置、可查看监测概览与地图。'
  },
  VIEWER: {
    text: '访客',
    type: 'info',
    desc: '全站只读：设备、告警、监测概览可看，不能做任何处置。'
  },
  ADMIN: {
    text: '系统管理员',
    type: 'danger',
    desc: '全部权限：设备增删改、标记误报、复原告警、新增用户。'
  }
}

const loading = ref(false)
const rows = ref([])

const dialogVisible = ref(false)
const submitting = ref(false)
const formRef = ref(null)

const form = reactive({
  username: '',
  realName: '',
  deptName: '',
  roleCode: 'OPERATOR',
  password: '',
  confirmPassword: ''
})

const rules = {
  username: [
    { required: true, message: '请填写登录账号', trigger: 'blur' },
    { min: 3, max: 32, message: '长度 3~32 位', trigger: 'blur' },
    { pattern: /^[A-Za-z0-9_.-]+$/, message: '只能包含字母、数字、_ . -', trigger: 'blur' }
  ],
  realName: [{ required: true, message: '请填写姓名', trigger: 'blur' }],
  password: [
    { required: true, message: '请填写初始口令', trigger: 'blur' },
    { min: 8, max: 64, message: '长度 8~64 位', trigger: 'blur' },
    { pattern: /^(?=.*[A-Za-z])(?=.*\d).+$/, message: '需同时包含字母和数字', trigger: 'blur' }
  ],
  confirmPassword: [
    { required: true, message: '请再输入一次口令', trigger: 'blur' },
    {
      validator: (rule, value, callback) => {
        if (value !== form.password) {
          callback(new Error('两次输入的口令不一致'))
        } else {
          callback()
        }
      },
      trigger: 'blur'
    }
  ]
}

async function loadUsers() {
  loading.value = true
  try {
    rows.value = await fetchUsers()
    rows.value.forEach((r) => {
      if (!r.roles) r.roles = []
    })
  } catch (e) {
    // 拦截器已提示（403 越权 / 网络错误）
  } finally {
    loading.value = false
  }
}

function openCreate() {
  resetForm()
  dialogVisible.value = true
}

function resetForm() {
  Object.assign(form, {
    username: '',
    realName: '',
    deptName: '',
    roleCode: 'OPERATOR',
    password: '',
    confirmPassword: ''
  })
  formRef.value?.clearValidate()
}

async function submit() {
  try {
    await formRef.value.validate()
  } catch (e) {
    return
  }

  // 选 ADMIN 时再确认一次：这是权限自扩散，不能靠一次点击完成
  if (form.roleCode === 'ADMIN') {
    try {
      await ElMessageBox.confirm(
        '即将创建一个系统管理员账号，拥有与当前账号同等的全部权限。确认继续？',
        '创建高权限账号',
        { type: 'warning', confirmButtonText: '确认创建', cancelButtonText: '返回修改' }
      )
    } catch (e) {
      return
    }
  }

  submitting.value = true
  try {
    // 每次提交都实时取公钥：认证服务重启会换 SM2 密钥对，
    // 缓存的旧公钥加密出来的密文服务端解不开
    const keyResp = await fetchPublicKey()
    const cipher = encrypt(form.password, keyResp.publicKey)
    const result = await createUser({
      username: form.username.trim(),
      password: cipher,
      realName: form.realName.trim(),
      deptName: form.deptName.trim() || undefined,
      roleCode: form.roleCode
    })
    dialogVisible.value = false
    await loadUsers()
    const perms = result.permissions?.length ? result.permissions.join('、') : '无'
    ElMessageBox.alert(
      h('div', [
        h('p', { style: 'margin:0 0 6px' }, `账号「${result.username}」已写入数据库。`),
        h('p', { style: 'margin:0 0 6px' }, `角色：${result.roleName}（${result.roleCode}）`),
        h('p', { style: 'margin:0' }, `权限：${perms}`)
      ]),
      '创建成功',
      { confirmButtonText: '知道了', type: 'success' }
    )
  } catch (e) {
    // 拦截器已弹出「账号已存在 / 口令解析失败 / 无权限」等具体原因
  } finally {
    submitting.value = false
  }
}

onMounted(async () => {
  await loadUsers()
  if (route.query.create === '1') {
    openCreate()
    // 用完即清：否则用户刷新用户管理页会莫名其妙又弹出新增框
    router.replace({ path: '/users' })
  }
})

// 已经停在本页时再点顶栏「新增用户」只会改 query，组件不会重新挂载，
// 这条 watch 保证第二次点击同样能打开弹窗
watch(() => route.query.create, (val) => {
  if (val === '1') {
    openCreate()
    router.replace({ path: '/users' })
  }
})
</script>

<style scoped>
.user-page {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
}

.sub {
  margin: 4px 0 0;
  font-size: 12.5px;
  color: var(--ink-500);
  line-height: 1.7;
}

.sub b {
  color: var(--brand-600);
  font-weight: 600;
}

.head-right {
  display: flex;
  gap: 8px;
}

.tip {
  border-radius: var(--radius-md);
}

.panel {
  background: #fff;
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-card);
  padding: 14px 16px;
}

.mono {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 13px;
  color: var(--ink-900);
}

.owner {
  margin-left: 8px;
}

.role-tag {
  margin-right: 4px;
}

.muted {
  color: var(--ink-300);
}

.badge {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 1px 9px 1px 7px;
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

.badge.on {
  color: #087443;
  background: #e9f9f1;
}

.badge.off {
  color: #b42318;
  background: #fef3f2;
}

.role-desc {
  margin-top: 4px;
  font-size: 11.5px;
  line-height: 1.6;
  color: var(--ink-500);
}

.role-warn {
  margin-top: 6px;
  padding: 7px 10px;
  border-radius: 6px;
  border: 1px solid #fcd5d1;
  background: #fef3f2;
  color: #b42318;
  font-size: 11.5px;
  line-height: 1.6;
}
</style>
