<script setup>
import { ElButton, ElIcon, ElInput, ElMessage, ElRadioButton, ElRadioGroup } from 'element-plus'
import 'element-plus/es/components/button/style/css'
import 'element-plus/es/components/icon/style/css'
import 'element-plus/es/components/input/style/css'
import 'element-plus/es/components/message/style/css'
import 'element-plus/es/components/radio-button/style/css'
import 'element-plus/es/components/radio-group/style/css'
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { request } from '../api.js'
import CaptchaField from '../shared/CaptchaField.vue'
import { useEmailCodeCooldown } from '../shared/useEmailCodeCooldown.js'
import { acceptSession } from '../session.js'
import { firstPage, registerMenuRoutes } from '../router.js'
import { validatePassword } from '../form.js'
import { mobileAuthorizationPath, readMobileAuthorization } from '../mobile-authorization.js'
import { User, Lock, ArrowRight } from '@element-plus/icons-vue'

const router = useRouter()
const form = reactive({ username: '', password: '', email: '', emailCode: '' })
const emailLogin = ref(false)
const captcha = ref(null)
const busy = ref(false)
const providers = ref([])
const { secondsLeft, startCooldown } = useEmailCodeCooldown()

onMounted(async () => {
  try {
    const { data } = await request('/admin/auth/oauth/providers')
    providers.value = data
  } catch {
    // 平台列表加载失败时仍可用账号密码或邮箱登录。
  }
})

/** 发起第三方登录并跳转到平台授权页。 */
async function loginWithProvider(provider) {
  if (busy.value) {
    return
  }
  busy.value = true
  try {
    const { data } = await request(`/admin/auth/oauth/${encodeURIComponent(provider.source)}/authorize`, {
      method: 'POST',
      body: { operation: 'LOGIN' },
    })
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

async function login() {
  if (busy.value) {
    return
  }
  if (!emailLogin.value
    && (!/^[A-Za-z0-9_]{3,64}$/.test(form.username.trim()) || !validatePassword(form.password))) {
    ElMessage.error('用户名须为 3–64 位字母、数字或下划线；密码为 8–64 个字符且 UTF-8 不超过 72 字节。')
    return
  }
  if (emailLogin.value
    && (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email.trim()) || form.email.trim().length > 254
      || !/^[0-9]{6}$/.test(form.emailCode))) {
    ElMessage.error('请输入账号绑定的邮箱和邮件中的六位验证码。')
    return
  }
  busy.value = true
  try {
    const path = emailLogin.value ? '/admin/auth/email-login' : '/admin/auth/login'
    const credentials = emailLogin.value
      ? { email: form.email.trim(), emailCode: form.emailCode }
      : { username: form.username.trim(), password: form.password }
    const { data } = await request(path, {
      method: 'POST',
      body: credentials,
      captcha: captcha.value.getValue(),
    })
    form.password = ''
    form.emailCode = ''
    await acceptSession(data)
    registerMenuRoutes()
    await router.replace(readMobileAuthorization() ? mobileAuthorizationPath : firstPage())
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    captcha.value?.refresh()
    busy.value = false
  }
}

/** 发送邮箱登录验证码，发送成功后仍需填写新图形验证码完成登录。 */
async function sendEmailCode() {
  if (busy.value || secondsLeft.value || !captcha.value?.ready) {
    return
  }
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email.trim()) || form.email.trim().length > 254) {
    ElMessage.error('请输入账号绑定的有效邮箱。')
    return
  }
  busy.value = true
  try {
    await request('/admin/auth/email-code', {
      method: 'POST',
      body: { email: form.email.trim() },
      captcha: captcha.value.getValue(),
      rateLimitInForm: true,
    })
    startCooldown()
    form.emailCode = ''
    ElMessage.success('验证码已发送，五分钟内有效。请填写邮件验证码和新图片中的数字；再次发送需等待一分钟。')
  } catch (failure) {
    if (failure.status === 429) {
      startCooldown(failure.retryAfter)
    }
    ElMessage.error(failure.message)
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
        <el-radio-group v-model="emailLogin" class="login-methods" size="large" :disabled="busy" aria-label="登录方式">
          <el-radio-button :value="false">账号密码</el-radio-button>
          <el-radio-button :value="true">邮箱验证码</el-radio-button>
        </el-radio-group>
        <form class="login-form" @submit.prevent="login">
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
          <CaptchaField ref="captcha" :request="request" endpoint="/admin/auth/captcha" :disabled="busy" />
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
          <div v-if="providers.length" class="oauth-buttons" aria-label="第三方登录">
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
