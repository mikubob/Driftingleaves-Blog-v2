<script setup>
import { useFormError } from '@/composables/useFormError.js'
import { useLatestRequest } from '@/composables/useLatestRequest.js'
import * as authApi from '@/api/auth.js'
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import CaptchaField from '@/components/form/CaptchaField.vue'
import { useEmailCodeCooldown } from '@/composables/useEmailCodeCooldown.js'
import { acceptSession } from '@/stores/session.js'
import { firstPage, registerMenuRoutes } from '@/router/index.js'
import { validatePassword } from '@/utils/form.js'
import { User, Lock, ArrowRight } from '@element-plus/icons-vue'

const { formError, reportFormError } = useFormError()

const router = useRouter()
const form = reactive({ username: '', password: '', email: '', emailCode: '' })
const emailLogin = ref(false)
const captcha = ref(null)
const busy = ref(false)
const providers = ref([])
const { secondsLeft, startCooldown } = useEmailCodeCooldown()

const { run, loading: providersLoading, error: providersError } = useLatestRequest()

/** 第三方平台加载失败时可单独重试，保留账号和邮箱登录入口。 */
function loadProviders() {
  return run(
    (signal) => authApi.getProviders({ signal }),
    ({ data }) => {
      providers.value = data
    }
  )
}

onMounted(loadProviders)

/**
 * 发起第三方登录并跳转到平台授权页。
 * @param {Object} provider 授权平台
 * @returns {Promise<void>}
 */
async function loginWithProvider(provider) {
  if (busy.value) {
    return
  }
  busy.value = true
  try {
    const { data } = await authApi.authorize(provider.source, 'LOGIN')
    const url = new URL(data.authorizationUrl)
    if (url.protocol !== 'https:') {
      throw new Error('授权地址无效。')
    }
    location.assign(url.href)
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    busy.value = false
  }
}

/**
 * 提交登录信息并加载账号菜单。
 * @returns {Promise<void>}
 */
async function login() {
  if (busy.value || !captcha.value?.ready) {
    return
  }
  formError.value = ''
  // 1. 按登录方式检查凭据，保留原始密码。
  if (!emailLogin.value
    && (!/^[A-Za-z0-9_]{3,64}$/.test(form.username.trim()) || !validatePassword(form.password))) {
    formError.value = '用户名须为 3–64 位字母、数字或下划线；密码为 8–64 个字符且 UTF-8 不超过 72 字节。'
    return
  }
  if (emailLogin.value
    && (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email.trim()) || form.email.trim().length > 254
      || !/^[0-9]{6}$/.test(form.emailCode))) {
    formError.value = '请输入账号绑定的邮箱和邮件中的六位验证码。'
    return
  }
  busy.value = true
  try {
    // 2. 仅提交当前方式需要的字段及图形验证码。
    const credentials = emailLogin.value
      ? { email: form.email.trim(), emailCode: form.emailCode }
      : { username: form.username.trim(), password: form.password }
    const { data } = await authApi.login(emailLogin.value, credentials, captcha.value.getValue())
    form.password = ''
    form.emailCode = ''
    // 3. 重新核验会话并注册菜单，再进入首页。
    await acceptSession(data)
    registerMenuRoutes()
    await router.replace(firstPage())
  } catch (failure) {
    reportFormError(failure)
  } finally {
    captcha.value?.refresh()
    busy.value = false
  }
}

/**
 * 发送邮箱登录验证码，发送成功后仍需填写新图形验证码完成登录。
 * @returns {Promise<void>}
 */
async function sendEmailCode() {
  if (busy.value || secondsLeft.value || !captcha.value?.ready) {
    return
  }
  formError.value = ''
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email.trim()) || form.email.trim().length > 254) {
    formError.value = '请输入账号绑定的有效邮箱。'
    return
  }
  busy.value = true
  try {
    // 1. 使用本次图形验证码发送邮件。
    await authApi.sendEmailCode(form.email.trim(), captcha.value.getValue())
    startCooldown()
    form.emailCode = ''
    ElMessage.success('验证码已发送，五分钟内有效。请填写邮件验证码和新图片中的数字；再次发送需等待一分钟。')
  } catch (failure) {
    // 2. 限流时按服务端给出的等待时间恢复倒计时。
    if (failure.status === 429) {
      startCooldown(failure.retryAfter)
    }
    reportFormError(failure)
  } finally {
    captcha.value?.refresh()
    busy.value = false
  }
}
</script>

<template>
  <main class="login-page">
    <div class="login-decoration" aria-hidden="true">
      <span>D</span>
      <span class="decoration-line"></span>
    </div>
    <section class="login-panel">
      <div class="login-box">
        <div class="brand-symbol login-brand" aria-hidden="true">
          <svg viewBox="0 0 48 48" width="48" height="48">
            <rect width="48" height="48" rx="12" fill="currentColor" />
            <path d="M13 30C10 16 24 11 36 12c1 12-4 26-18 23m-4 1 16-18m-8 9v-8m0 8h8" fill="none" stroke="var(--admin-action-text, #fafafa)" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        </div>
        <h1>管理控制台</h1>
        <el-radio-group v-model="emailLogin" @change="formError = ''" class="login-methods" size="large" :disabled="busy" aria-label="登录方式">
          <el-radio-button :value="false">账号密码</el-radio-button>
          <el-radio-button :value="true">邮箱验证码</el-radio-button>
        </el-radio-group>
        <form class="login-form" @submit.prevent="login">
          <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
          <template v-if="!emailLogin">
            <label for="username">用户名</label>
            <el-input
              id="username"
              v-model="form.username"
              size="large"
              autocomplete="username"
              placeholder="请输入用户名"
              :disabled="busy"
            >
              <template #prefix><el-icon aria-hidden="true"><User /></el-icon></template>
            </el-input>
            <label for="password">登录密码</label>
            <el-input
              id="password"
              v-model="form.password"
              size="large"
              type="password"
              show-password
              autocomplete="current-password"
              placeholder="请输入登录密码"
              :disabled="busy"
            >
              <template #prefix><el-icon aria-hidden="true"><Lock /></el-icon></template>
            </el-input>
          </template>
          <template v-else>
            <label for="email">绑定邮箱</label>
            <el-input id="email" v-model="form.email" type="email" size="large" autocomplete="email"
              maxlength="254" placeholder="请输入账号绑定的邮箱" :disabled="busy" />
            <label for="email-code">邮箱验证码</label>
            <el-input id="email-code" v-model="form.emailCode" size="large" inputmode="numeric"
              autocomplete="one-time-code" maxlength="6" placeholder="邮件中的六位数字" :disabled="busy" />
          </template>
          <CaptchaField ref="captcha" :disabled="busy" />
          <el-button
            v-if="emailLogin"
            :disabled="busy || !captcha?.ready || secondsLeft > 0"
            @click="sendEmailCode"
          >
            {{ secondsLeft ? `${secondsLeft} 秒后重发` : '发送邮箱验证码' }}
          </el-button>
          <el-button
            class="login-submit"
            type="primary"
            size="large"
            native-type="submit"
            :loading="busy"
            :disabled="!captcha?.ready"
          >
            登 录
            <el-icon aria-hidden="true"><ArrowRight /></el-icon>
          </el-button>
          <p v-if="providersLoading" role="status">正在加载第三方登录方式…</p>
          <div v-else-if="providersError" role="alert">
            第三方登录方式加载失败，{{ providersError }}
            <el-button native-type="button" link :disabled="busy" @click="loadProviders">重试</el-button>
          </div>
          <div v-else-if="providers.length" class="oauth-buttons" aria-label="第三方登录">
            <el-button v-for="provider in providers" :key="provider.source" native-type="button"
              :disabled="busy" @click="loginWithProvider(provider)">
              {{ provider.displayName }} 登录
            </el-button>
          </div>
        </form>
      </div>
      <footer>© {{ new Date().getFullYear() }} Drifting Leaves</footer>
    </section>
  </main>
</template>
