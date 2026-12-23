<script setup>
/**
 * 后台登录页面 - 提供管理控制台的身份认证入口界面
 * 支持账号密码登录、绑定邮箱验证码登录、图形验证码校验以及第三方 OAuth 授权登录，认证成功后初始化会话与动态菜单路由。
 */
import { useFormError, validatePassword } from '@/utils/form.js'
import { useLatestRequest } from '@/composables/useList.js'
import * as authApi from '@/api/auth.js'
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import CaptchaField from '@/components/form/CaptchaField.vue'
import { useEmailCodeCooldown } from '@/composables/useEmailCodeCooldown.js'
import { acceptSession } from '@/stores/session.js'
import { firstPage, registerMenuRoutes } from '@/router/index.js'
import { User, Lock, ArrowRight } from '@element-plus/icons-vue'

// 表单错误提示、路由实例与登录交互状态
const { formError, reportFormError } = useFormError()
const router = useRouter()
const form = reactive({ username: '', password: '', email: '', emailCode: '' })
const emailLogin = ref(false)
const captcha = ref(null)
const busy = ref(false)
const providers = ref([])
const { secondsLeft, startCooldown } = useEmailCodeCooldown()

// 第三方登录平台列表请求状态
const { run, loading: providersLoading, error: providersError } = useLatestRequest()

/**
 * 加载可用的第三方 OAuth 登录平台列表
 * 加载失败时不影响常规账号密码与邮箱验证码登录，并允许用户单独点击重试。
 *
 * @returns {Promise<void>} 平台列表查询 Promise
 */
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
 * 发起第三方 OAuth 登录并跳转至外部授权页面
 * 仅允许跳转 HTTPS 协议的授权地址以防止不安全重定向。
 *
 * @param {Object} provider 第三方登录平台配置项
 * @returns {Promise<void>} 授权地址获取与跳转流程 Promise
 */
async function loginWithProvider(provider) {
  if (busy.value) {
    return
  }
  busy.value = true
  try {
    // 1. 向服务端申请本次 OAuth 登录授权地址并校验 HTTPS 协议
    const { data } = await authApi.authorize(provider.source, 'LOGIN')
    const url = new URL(data.authorizationUrl)
    if (url.protocol !== 'https:') {
      throw new Error('授权地址无效。')
    }
    // 2. 跳转至第三方平台授权页
    location.assign(url.href)
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    busy.value = false
  }
}

/**
 * 提交登录凭据并初始化后台会话与动态菜单
 * 根据当前选中的登录方式分别校验输入并提交图形验证码，登录成功后注册菜单路由并进入默认首页。
 *
 * @returns {Promise<void>} 登录流程完成后的 Promise
 */
async function login() {
  if (busy.value || !captcha.value?.ready) {
    return
  }
  formError.value = ''
  // 1. 按当前登录方式校验用户名/密码或邮箱/六位验证码，保留原始密码字符不做裁剪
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
    // 2. 组装对应登录方式凭据及图形验证码提交认证，成功后立即清空敏感输入
    const credentials = emailLogin.value
      ? { email: form.email.trim(), emailCode: form.emailCode }
      : { username: form.username.trim(), password: form.password }
    const { data } = await authApi.login(emailLogin.value, credentials, captcha.value.getValue())
    form.password = ''
    form.emailCode = ''
    // 3. 写入并核验全局会话、注册动态菜单路由后跳转首个有权限页面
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
 * 发送邮箱登录验证码
 * 发送时会消耗当前图形验证码，完成后刷新图形验证码并启动冷却倒计时；遇 429 限流时同步服务端剩余冷却秒数。
 *
 * @returns {Promise<void>} 发送流程完成后的 Promise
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
    // 1. 携带当前图形验证码请求发送邮件验证码并启动重发冷却
    await authApi.sendEmailCode(form.email.trim(), captcha.value.getValue())
    startCooldown()
    form.emailCode = ''
    ElMessage.success('验证码已发送，五分钟内有效。请填写邮件验证码和新图片中的数字；再次发送需等待一分钟。')
  } catch (failure) {
    // 2. 触发限流（429）时按服务端返回的等待时长同步倒计时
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
