<script setup>
/**
 * 账号绑定邮箱字段组件 - 提供邮箱编辑与换绑验证码发送及冷却控制
 * 当新输入邮箱与当前已绑定邮箱不同且非空时，自动展开六位验证码输入框与发送按钮，并兼容服务端 429 限流倒计时。
 */
import { useFormError } from '@/utils/form.js'
import { computed, ref, watch } from 'vue'
import { request } from '@/utils/request.js'
import { useEmailCodeCooldown } from '@/composables/useEmailCodeCooldown.js'

// 组件入参：当前已绑定邮箱、发送验证码接口路径及禁用状态
const props = defineProps({
  currentEmail: { type: String, default: '' },
  codePath: { type: String, required: true },
  disabled: Boolean,
})

// 双向绑定模型：默认模型为邮箱地址，具名模型 code 为新邮箱验证码
const email = defineModel({ type: String, required: true })
const code = defineModel('code', { type: String, required: true })

// 发送状态、表单错误管理与重发倒计时状态
const sending = ref(false)
const { formError, reportFormError } = useFormError()
const { secondsLeft, startCooldown } = useEmailCodeCooldown()

// 规范化后的邮箱字符串及是否触发换绑验证的判定
const normalizedEmail = computed(() => email.value.trim().toLowerCase())
const needsCode = computed(() => normalizedEmail.value !== ''
  && normalizedEmail.value !== props.currentEmail.toLowerCase())

// 修改目标邮箱时清空旧错误提示和已填验证码，防止提交错配验证码
watch(email, () => {
  formError.value = ''
  code.value = ''
})

/**
 * 向当前填写的新邮箱发送换绑验证码
 * 先进行本地格式与可发送条件校验，再请求服务端发信并在成功或触发限流时启动倒计时。
 *
 * @returns {Promise<void>} 发送流程执行结果
 */
async function sendCode() {
  // 1. 守卫校验：处于禁用、发送中、冷却中或未变更邮箱时不重复发信
  if (props.disabled || sending.value || secondsLeft.value || !needsCode.value) {
    return
  }
  formError.value = ''
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(normalizedEmail.value)) {
    formError.value = '请输入有效的新邮箱。'
    return
  }

  // 2. 向指定接口发送新邮箱验证码请求，成功后开启冷却并清空旧输入
  sending.value = true
  try {
    await request(props.codePath, {
      method: 'POST',
      body: { email: normalizedEmail.value },
      rateLimitInForm: true,
    })
    startCooldown()
    code.value = ''
    ElMessage.success('验证码已发送到新邮箱。')
  } catch (failure) {
    // 3. 命中限流（429）时按服务端返回的等待秒数恢复倒计时，并展示错误原因
    if (failure.status === 429) {
      startCooldown(failure.retryAfter)
    }
    reportFormError(failure)
  } finally {
    sending.value = false
  }
}
</script>

<template>
  <label>
    绑定邮箱
    <el-input
      v-model.trim="email"
      type="email"
      maxlength="254"
      :required="Boolean(currentEmail)"
      :disabled="disabled || sending"
    />
  </label>
  <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
  <label v-if="needsCode">
    新邮箱验证码
    <el-input
      v-model="code"
      inputmode="numeric"
      autocomplete="one-time-code"
      maxlength="6"
      pattern="[0-9]{6}"
      required
      :disabled="disabled"
    />
  </label>
  <el-button
    v-if="needsCode || secondsLeft"
    type="primary"
    native-type="button"
    :loading="sending"
    :disabled="disabled || !needsCode || secondsLeft > 0"
    @click="sendCode"
  >
    {{ secondsLeft ? `${secondsLeft} 秒后重发` : '发送验证码到新邮箱' }}
  </el-button>
</template>
