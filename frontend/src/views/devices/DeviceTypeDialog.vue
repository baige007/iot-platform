<template>
  <el-dialog
    :model-value="modelValue"
    title="设备类型管理"
    width="860px"
    top="8vh"
    :close-on-click-modal="false"
    @update:model-value="$emit('update:modelValue', $event)"
    @open="load"
  >
    <div class="editor">
      <el-input v-model="form.typeCode" placeholder="类型编码，如 manhole" class="w-code" :disabled="!!editingId" />
      <el-input v-model="form.typeName" placeholder="类型名称，如 智能井盖" class="w-name" />
      <el-input-number v-model="form.sortNo" :min="0" :max="9999" controls-position="right" class="w-sort" />
      <el-input-number
        v-model="form.lowPowerThreshold"
        :precision="2"
        :min="0"
        controls-position="right"
        placeholder="低电阈值"
        class="w-power"
      />
      <el-button type="primary" :loading="saving" @click="submit">
        {{ editingId ? '保存修改' : '新增' }}
      </el-button>
      <el-button v-if="editingId" @click="resetForm">取消</el-button>
    </div>

    <el-table :data="types" size="small" height="380" border>
      <el-table-column prop="typeCode" label="编码" width="150" />
      <el-table-column prop="typeName" label="名称" min-width="150" />
      <el-table-column prop="sortNo" label="排序" width="80" align="center" />
      <el-table-column label="低电阈值" width="110" align="center">
        <template #default="{ row }">
          {{ row.lowPowerThreshold ?? '—' }}
        </template>
      </el-table-column>
      <el-table-column label="操作" width="140" align="center">
        <template #default="{ row }">
          <el-button link type="primary" @click="edit(row)">编辑</el-button>
          <el-button link type="danger" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <template #footer>
      <span class="foot-hint">类型被设备引用时无法删除，需先把设备调整到其它类型</span>
      <el-button @click="$emit('update:modelValue', false)">关闭</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createDeviceType,
  deleteDeviceType,
  fetchDeviceTypes,
  updateDeviceType
} from '@/api/device'

defineProps({
  modelValue: { type: Boolean, default: false }
})
const emit = defineEmits(['update:modelValue', 'changed'])

const types = ref([])
const saving = ref(false)
const editingId = ref(null)

const form = reactive({
  typeCode: '',
  typeName: '',
  sortNo: 0,
  lowPowerThreshold: null
})

async function load() {
  resetForm()
  types.value = await fetchDeviceTypes()
}

function resetForm() {
  editingId.value = null
  Object.assign(form, { typeCode: '', typeName: '', sortNo: 0, lowPowerThreshold: null })
}

function edit(row) {
  editingId.value = row.id
  Object.assign(form, {
    typeCode: row.typeCode,
    typeName: row.typeName,
    sortNo: row.sortNo ?? 0,
    lowPowerThreshold: row.lowPowerThreshold ?? null
  })
}

async function submit() {
  if (!form.typeCode.trim() || !form.typeName.trim()) {
    ElMessage.warning('编码与名称都要填')
    return
  }
  saving.value = true
  try {
    if (editingId.value) {
      await updateDeviceType(editingId.value, { ...form })
      ElMessage.success('已保存')
    } else {
      await createDeviceType({ ...form })
      ElMessage.success('已新增')
    }
    resetForm()
    await load()
    emit('changed')
  } catch (e) {
    ElMessage.error(e.message || '保存失败')
  } finally {
    saving.value = false
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(`确认删除类型「${row.typeName}」？`, '提示', { type: 'warning' })
  } catch (e) {
    return
  }
  try {
    await deleteDeviceType(row.id)
    ElMessage.success('已删除')
    await load()
    emit('changed')
  } catch (e) {
    ElMessage.error(e.message || '删除失败')
  }
}
</script>

<style scoped>
.editor {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}

.w-code {
  width: 170px;
}

.w-name {
  width: 200px;
}

.w-sort {
  width: 100px;
}

.w-power {
  width: 130px;
}

.foot-hint {
  float: left;
  color: var(--ink-300);
  font-size: 12px;
  line-height: 32px;
}
</style>
