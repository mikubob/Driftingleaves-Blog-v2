<script setup>
import { useFormError } from '@/composables/useFormError.js'
import { computed, ref, watch } from 'vue'
import { request } from '@/utils/request.js'
import { useEmailCodeCooldown } from '@/composables/useEmailCodeCooldown.js'

const props = defineProps({
  currentEmail: { type: String, default: '' },
  codePath: { type: String, required: true },
  disabled: Boolean,
})
const email = defineModel({ type: String, required: true })
const code = defineModel('code', { type: String, required: true })
const sending = ref(false)
const { formError, reportFormError } = useFormError()
const { secondsLeft, startCooldown } = useEmailCodeCooldown()
const normalizedEmail = computed(() => email.value.trim().toLowerCase())
const needsCode = computed(() => normalizedEmail.value !== ''
  && normalizedEmail.value !== props.currentEmail.toLowerCase())

watch(email, () => {
  formError.value = ''
  code.value = ''
})

/**
 * 向当前填写的新邮箱发送换绑验证码。
 * @returns {Promise<void>}
 */
async function sendCode() {
  if (props.disabled || sending.value || secondsLeft.value || !needsCode.value) {
    return
  }
  formError.value = ''
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(normalizedEmail.value)) {
    formError.value = '请输入有效的新邮箱。'
    return
  }
  sending.value = true
  try {
    // 1. 换绑验证码只发送到本次输入的新邮箱。
    await request(props.codePath, {
      method: 'POST',
      body: { email: normalizedEmail.value },
      rateLimitInForm: true,
    })
    startCooldown()
    code.value = ''
    ElMessage.success('验证码已发送到新邮箱。')
  } catch (failure) {
    // 2. 限流时按服务端给出的等待时间恢复倒计时。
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
