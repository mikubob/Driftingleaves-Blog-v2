<script setup>
/**
 * 批量封禁 IP 参数弹窗组件 - 收集批量封禁操作的到期时间或永久封禁选项
 * 由 BatchActions 在触发访客 IP 封禁时按需异步加载，每次打开自动重置表单并校验截止时间晚于当前时刻。
 */
import { ref, watch } from 'vue'

// 组件入参：弹窗显隐控制、风险警示文案、提交忙碌态及禁用状态
const props = defineProps({
  modelValue: Boolean,
  warning: { type: String, default: '' },
  busy: Boolean,
  disabled: Boolean,
})

// 对外事件：update:modelValue 同步开关状态，confirm 回传封禁截止时间载荷
const emit = defineEmits(['update:modelValue', 'confirm'])

// 弹窗内部表单状态：截止时间、永久封禁开关与校验错误信息
const blockedUntil = ref(null)
const permanent = ref(false)
const error = ref('')

// 每次打开弹窗时重置时间选择、永久开关与错误文案，防止残留上次输入
watch(
  () => props.modelValue,
  (visible) => {
    if (visible) {
      blockedUntil.value = null
      permanent.value = false
      error.value = ''
    }
  },
  { immediate: true },
)

/**
 * 关闭批量封禁参数弹窗
 * 提交进行中（busy）时阻止关闭，避免打断正在执行的批量封禁流程。
 *
 * @returns {void}
 */
function close() {
  if (props.busy) {
    return
  }
  emit('update:modelValue', false)
}

/**
 * 校验封禁期限参数并向父组件提交
 * 未勾选永久封禁时必须选择晚于当前时间的有效日期，校验通过后转换为 ISO 字符串透传。
 *
 * @returns {void}
 */
function submit() {
  // 1. 忙碌或禁用态下忽略重复点击
  if (props.busy || props.disabled) {
    return
  }
  // 2. 校验非永久封禁时必须提供未来的有效时间点
  if (!permanent.value && !(blockedUntil.value instanceof Date && blockedUntil.value.getTime() > Date.now())) {
    error.value = '请选择晚于当前时间的结束时间，或明确勾选永久限制。'
    return
  }
  // 3. 清空错误提示并派发格式化后的封禁参数
  error.value = ''
  emit('confirm', {
    blockedUntil: permanent.value ? null : blockedUntil.value.toISOString(),
  })
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    title="批量封禁 IP"
    width="460px"
    :close-on-click-modal="!busy"
    :close-on-press-escape="!busy"
    :show-close="!busy"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <p>{{ warning }}</p>
    <p v-if="error" role="alert" class="error-text">{{ error }}</p>
    <el-checkbox v-model="permanent" :disabled="busy">永久封禁</el-checkbox>
    <el-date-picker
      v-model="blockedUntil"
      type="datetime"
      placeholder="选择限制结束时间"
      aria-label="批量限制结束时间"
      :disabled="permanent || busy"
    />
    <template #footer>
      <el-button :disabled="busy" @click="close">取消</el-button>
      <el-button type="primary" :disabled="disabled" :loading="busy" @click="submit">继续</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.el-date-editor {
  max-width: 100%;
  margin: 12px 0;
}
</style>
