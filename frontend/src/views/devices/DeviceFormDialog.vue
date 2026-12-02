<template>
  <el-dialog
    :model-value="modelValue"
    :title="device ? '编辑设备' : '新增设备'"
    width="720px"
    top="6vh"
    destroy-on-close
    :close-on-click-modal="false"
    @update:model-value="$emit('update:modelValue', $event)"
    @open="onOpen"
  >
    <el-form ref="formRef" :model="form" :rules="rules" label-width="92px" class="dev-form">
      <div class="grid">
        <el-form-item label="设备编号" prop="deviceNo">
          <el-input v-model="form.deviceNo" placeholder="如 SAE_00534_CH1" maxlength="64" />
        </el-form-item>
        <el-form-item label="设备名称" prop="deviceName">
          <el-input v-model="form.deviceName" placeholder="如 绿地区in" maxlength="128" />
        </el-form-item>

        <el-form-item label="设备类型" prop="typeId">
          <el-select v-model="form.typeId" placeholder="请选择类型" filterable class="w100">
            <el-option v-for="t in types" :key="t.id" :label="t.typeName" :value="t.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="所属分组" prop="groupId">
          <el-tree-select
            v-model="form.groupId"
            :data="groupTree"
            :props="{ label: 'groupName', children: 'children' }"
            node-key="id"
            check-strictly
            clearable
            placeholder="可不选"
            class="w100"
          />
        </el-form-item>

        <el-form-item label="设备厂商">
          <el-select v-model="form.vendorId" placeholder="可不选" clearable class="w100">
            <el-option v-for="v in vendors" :key="v.id" :label="v.vendorName" :value="v.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="安装日期">
          <el-date-picker
            v-model="form.installDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="选择日期"
            class="w100"
          />
        </el-form-item>

        <el-form-item label="经度" prop="longitude">
          <el-input-number
            v-model="form.longitude"
            :precision="6"
            :step="0.0001"
            :min="-180"
            :max="180"
            controls-position="right"
            class="w100"
          />
        </el-form-item>
        <el-form-item label="纬度" prop="latitude">
          <el-input-number
            v-model="form.latitude"
            :precision="6"
            :step="0.0001"
            :min="-90"
            :max="90"
            controls-position="right"
            class="w100"
          />
        </el-form-item>
      </div>

      <el-form-item label="安装地址" prop="address">
        <el-input v-model="form.address" placeholder="如 兰州新区绿地智慧金融城东侧" maxlength="255" />
      </el-form-item>

      <div class="grid">
        <el-form-item label="设备状态">
          <el-radio-group v-model="form.status">
            <el-radio :value="1">在线</el-radio>
            <el-radio :value="0">离线</el-radio>
            <el-radio :value="2">禁用</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="布防 / 校准">
          <div class="switches">
            <el-switch v-model="form.armStatus" :active-value="1" :inactive-value="0" active-text="布防" />
            <el-switch
              v-model="form.calibrateFlag"
              :active-value="1"
              :inactive-value="0"
              active-text="需校准"
            />
          </div>
        </el-form-item>
      </div>

      <p class="tip">
        <el-icon><InfoFilled /></el-icon>
        <span>
          设备状态实际由接入服务按心跳维护，这里手工填写仅用于演示与数据初始化；
          真实环境中「在线」应由设备上报决定，不应由人工设置。
        </span>
      </p>
    </el-form>

    <template #footer>
      <el-button @click="$emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="saving" @click="submit">保存</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { createDevice, updateDevice } from '@/api/device'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  device: { type: Object, default: null },
  types: { type: Array, default: () => [] },
  vendors: { type: Array, default: () => [] },
  groupTree: { type: Array, default: () => [] }
})
const emit = defineEmits(['update:modelValue', 'saved'])

const formRef = ref(null)
const saving = ref(false)

const emptyForm = () => ({
  deviceNo: '',
  deviceName: '',
  typeId: null,
  groupId: null,
  vendorId: null,
  longitude: 103.7123,
  latitude: 36.5214,
  address: '',
  status: 0,
  armStatus: 1,
  calibrateFlag: 0,
  installDate: null
})

const form = reactive(emptyForm())

/**
 * 校验规则与后端 `DeviceDto.SaveRequest` 保持一致。
 * 前端校验只是为了少一次往返，服务端仍然会再校验一遍——两处都写是刻意的，
 * 不能因为「前端已经校验过」就省掉后端校验。
 */
const rules = {
  deviceNo: [
    { required: true, message: '请输入设备编号', trigger: 'blur' },
    {
      pattern: /^[A-Za-z0-9_-]{4,64}$/,
      message: '4–64 位字母、数字、下划线或短横线',
      trigger: 'blur'
    }
  ],
  deviceName: [{ required: true, message: '请输入设备名称', trigger: 'blur' }],
  typeId: [{ required: true, message: '请选择设备类型', trigger: 'change' }],
  longitude: [{ required: true, message: '请输入经度', trigger: 'blur' }],
  latitude: [{ required: true, message: '请输入纬度', trigger: 'blur' }]
}

function onOpen() {
  Object.assign(form, emptyForm())
  if (props.device) {
    Object.assign(form, {
      deviceNo: props.device.deviceNo,
      deviceName: props.device.deviceName,
      typeId: props.device.typeId,
      groupId: props.device.groupId ?? null,
      vendorId: props.device.vendorId ?? null,
      longitude: Number(props.device.longitude),
      latitude: Number(props.device.latitude),
      address: props.device.address || '',
      status: props.device.status ?? 0,
      armStatus: props.device.armStatus ?? 1,
      calibrateFlag: props.device.calibrateFlag ?? 0,
      installDate: props.device.installDate || null
    })
  }
  formRef.value?.clearValidate()
}

async function submit() {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) {
    return
  }
  saving.value = true
  try {
    const payload = { ...form }
    if (props.device) {
      await updateDevice(props.device.id, payload)
      ElMessage.success('已保存')
    } else {
      await createDevice(payload)
      ElMessage.success('已新增')
    }
    emit('saved')
    emit('update:modelValue', false)
  } catch (e) {
    // 业务错误（编号重复、类型不存在等）由拦截器抛出，这里统一提示
    ElMessage.error(e.message || '保存失败')
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 18px;
}

.w100 {
  width: 100%;
}

.switches {
  display: flex;
  gap: 22px;
  align-items: center;
}

.tip {
  display: flex;
  gap: 8px;
  margin: 4px 0 0;
  padding: 9px 12px;
  border-radius: 8px;
  background: #f5f8ff;
  border: 1px solid #e3ecff;
  color: #4a5e80;
  font-size: 12px;
  line-height: 1.7;
}

.tip .el-icon {
  margin-top: 2px;
  color: var(--brand-600);
  flex: none;
}

@media (max-width: 720px) {
  .grid {
    grid-template-columns: 1fr;
  }
}
</style>
