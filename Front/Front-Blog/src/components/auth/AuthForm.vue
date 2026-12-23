<script setup>
/**
 * 统一登录注册表单组件 - 支持账号密码登录、邮箱验证码登录、新用户注册及第三方 OAuth 登录
 * 负责表单模式切换、前端字段校验、图形与邮箱验证码联动、会话写入以及弹窗/整页 OAuth 授权。
 */
import { computed, onBeforeUnmount, reactive, ref } from 'vue'
import {
  authorizeOAuth, getOAuthProviders,
  loginWithEmail, loginWithPassword, registerAccount, requestEmailCode,
} from '@/api/auth.js'
import { validatePassword } from '@/utils/format.js'
import { acceptSession } from '@/stores/session.js'
import { useOAuthPopup } from '@/composables/useOAuthPopup.js'
import { useResource } from '@/composables/useResource.js'
import ResourceState from '@/components/common/ResourceState.vue'
import CaptchaField from '@/components/auth/CaptchaField.vue'
import { useEmailCodeCooldown } from '@/composables/useEmailCodeCooldown.js'

// 组件入参：popup 为 true 时第三方登录采用弹窗模式，保留当前浏览页面
const props = defineProps({ popup: Boolean })

// 表单模式切换状态（登录/注册、账号密码/邮箱验证码）
const register = ref(false)
const emailLogin = ref(false)
const formMode = computed(() => {
  if (register.value) {
    return 'register'
  }
  return emailLogin.value ? 'login-email' : 'login-password'
})

// 表单数据、图形验证码引用、提交锁与错误提示状态
const form = reactive({ username: '', password: '', nickname: '', email: '', emailCode: '' })
const captcha = ref(null)
const busy = ref(false)
const formError = ref('')
const { secondsLeft, startCooldown } = useEmailCodeCooldown()

/**
 * 切换登录或注册主标签页，并重置敏感输入与错误提示
 *
 * @param {boolean} next 是否切换至注册模式
 * @returns {void}
 */
function switchRegister(next) {
  if (busy.value || register.value === next) {
    return
  }
  formError.value = ''
  form.password = ''
  form.emailCode = ''
  register.value = next
}

/**
 * 切换账号密码登录或邮箱验证码登录方式，并重置敏感输入
 *
 * @param {boolean} next 是否切换至邮箱验证码登录
 * @returns {void}
 */
function switchEmailLogin(next) {
  if (busy.value || emailLogin.value === next) {
    return
  }
  formError.value = ''
  form.password = ''
  form.emailCode = ''
  emailLogin.value = next
}

// 主提交按钮文案，根据加载状态和表单模式动态变化
const submitLabel = computed(() => {
  if (busy.value) {
    return '请稍候…'
  }
  return register.value ? '创建账号 →' : '登录 →'
})

// 第三方 OAuth 弹窗控制、页面取消信号及已启用平台列表资源
const popupFlow = useOAuthPopup()
const page = new AbortController()
onBeforeUnmount(() => page.abort())
const providers = useResource(() => true, async (signal) => {
  const { data } = await getOAuthProviders(signal)
  return data
})

/**
 * 根据当前表单模式提交注册或登录请求
 * 提交前仅校验当前模式必需字段，请求结束后无论成败均刷新图形验证码。
 *
 * @returns {Promise<void>}
 */
async function submit() {
  if (busy.value || !captcha.value?.ready) {
    return
  }
  formError.value = ''
  // 1. 按当前登录或注册模式校验必需字段格式
  if ((!emailLogin.value || register.value)
    && (!/^[A-Za-z0-9_]{3,64}$/.test(form.username.trim()) || !validatePassword(form.password))) {
    formError.value = '账号为 3–64 位字母、数字或下划线；密码为 8–64 个字符且 UTF-8 不超过 72 字节。'
    return
  }
  if ((register.value || emailLogin.value)
    && (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email.trim()) || !/^[0-9]{6}$/.test(form.emailCode))) {
    formError.value = '请输入有效邮箱和邮件中的六位验证码。'
    return
  }
  if (register.value && (!form.nickname.trim() || [...form.nickname.trim()].length > 64)) {
    formError.value = '昵称需为 1–64 个字符。'
    return
  }
  busy.value = true
  try {
    // 2. 注册分支：提交注册并在成功后切回密码登录，保留已填账号方便直接登录
    const body = { username: form.username.trim(), password: form.password }
    if (register.value) {
      body.nickname = form.nickname.trim()
      body.email = form.email.trim()
      body.emailCode = form.emailCode
      await registerAccount(body, captcha.value.getValue())
      register.value = false
      emailLogin.value = false
      form.emailCode = ''
      form.password = ''
      ElMessage.success('注册成功，请使用刚才的账号密码登录。')
      return
    }
    // 3. 登录分支：按登录方式构造凭据，核验会话写入后再清空敏感输入
    const login = emailLogin.value ? loginWithEmail : loginWithPassword
    const credentials = emailLogin.value ? { email: form.email.trim(), emailCode: form.emailCode } : body
    const { data } = await login(credentials, captcha.value.getValue())
    await acceptSession(data)
    form.password = ''
    form.emailCode = ''
  } catch (failure) {
    if (failure.fields?.length) {
      formError.value = failure.fields[0].message
      return
    }
    ElMessage.error(failure.message)
  } finally {
    captcha.value?.refresh()
    busy.value = false
  }
}

/**
 * 发送注册或登录所需的邮箱验证码
 * 发送请求会消费当前图形验证码，完成后刷新图形码并启动重发冷却倒计时。
 *
 * @returns {Promise<void>}
 */
async function sendEmailCode() {
  if (busy.value || secondsLeft.value || !captcha.value?.ready) {
    return
  }
  formError.value = ''
  // 1. 校验收件邮箱格式与长度上限
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email.trim()) || form.email.trim().length > 254) {
    formError.value = '请输入有效邮箱。'
    return
  }
  busy.value = true
  try {
    // 2. 携带用途与图形验证码请求发送邮件，成功后启动冷却并提示使用新图形码
    await requestEmailCode({
      email: form.email.trim(), purpose: register.value ? 'REGISTER' : 'LOGIN',
    }, captcha.value.getValue())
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

/**
 * 发起第三方 OAuth 平台登录授权
 * 弹窗模式下等待子窗口回传会话；整页模式下获取授权地址并直接跳转。
 *
 * @param {object} provider 第三方平台配置对象
 * @returns {Promise<void>}
 */
async function authorize(provider) {
  if (busy.value) {
    return
  }
  busy.value = true
  try {
    // 1. 弹窗模式：在独立授权窗口中完成登录并同步会话
    if (props.popup) {
      const result = await popupFlow.open(provider.source, 'LOGIN')
      if (result) {
        await acceptSession(result.session)
      }
      return
    }
    // 2. 整页模式：请求平台授权链接并重定向
    const { data } = await authorizeOAuth(provider.source, 'LOGIN', page.signal)
    if (!page.signal.aborted) {
      location.assign(data.authorizationUrl)
    }
  } catch (failure) {
    if (!page.signal.aborted) {
      ElMessage.error(failure.message)
    }
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="auth-form">
    <div class="auth-tabs" role="tablist" aria-label="账号操作" :style="{ '--active-tab': register ? 1 : 0 }">
      <button
        type="button"
        role="tab"
        :aria-selected="!register"
        :class="{ selected: !register }"
        :disabled="busy"
        @click="switchRegister(false)"
      >
        登录
      </button>
      <button
        type="button"
        role="tab"
        :aria-selected="register"
        :class="{ selected: register }"
        :disabled="busy"
        @click="switchRegister(true)"
      >
        注册账号
      </button>
    </div>
    <div class="auth-collapsible auth-subtabs-wrap" :class="{ 'is-collapsed': register }" :aria-hidden="register">
      <div class="auth-collapsible-inner">
        <div class="auth-tabs auth-subtabs" role="tablist" aria-label="登录方式" :style="{ '--active-tab': emailLogin ? 1 : 0 }">
          <button
            type="button"
            role="tab"
            :aria-selected="!emailLogin"
            :tabindex="register ? -1 : 0"
            :class="{ selected: !emailLogin }"
            :disabled="busy"
            @click="switchEmailLogin(false)"
          >
            账号密码
          </button>
          <button
            type="button"
            role="tab"
            :aria-selected="emailLogin"
            :tabindex="register ? -1 : 0"
            :class="{ selected: emailLogin }"
            :disabled="busy"
            @click="switchEmailLogin(true)"
          >
            邮箱验证码
          </button>
        </div>
      </div>
    </div>
    <form @submit.prevent="submit" @input="formError = ''">
      <fieldset :disabled="busy">
        <Transition name="auth-switch" mode="out-in">
          <div :key="formMode" class="auth-fields">
            <template v-if="register || !emailLogin">
              <label for="auth-username">用户名</label>
              <input
                id="auth-username"
                v-model="form.username"
                autocomplete="username"
                pattern="[A-Za-z0-9_]{3,64}"
                maxlength="64"
                required
                placeholder="字母、数字或下划线"
              />
            </template>
            <template v-if="register">
              <label for="auth-nickname">昵称</label>
              <input
                id="auth-nickname"
                v-model="form.nickname"
                maxlength="64"
                autocomplete="nickname"
                required
                placeholder="希望大家怎样称呼你"
              />
            </template>
            <template v-if="register || !emailLogin">
              <label for="auth-password">密码</label>
              <input
                id="auth-password"
                v-model="form.password"
                type="password"
                :autocomplete="register ? 'new-password' : 'current-password'"
                required
                placeholder="8–64 个字符"
              />
            </template>
            <template v-if="register || emailLogin">
              <label for="auth-email">邮箱</label>
              <input id="auth-email" v-model="form.email" type="email" autocomplete="email" maxlength="254" required />
              <label for="auth-email-code">邮箱验证码</label>
              <input id="auth-email-code" v-model="form.emailCode" inputmode="numeric" autocomplete="one-time-code"
                pattern="[0-9]{6}" maxlength="6" required placeholder="邮件中的六位数字" />
            </template>
          </div>
        </Transition>
        <p v-if="formError" class="error-text" role="alert">{{ formError }}</p>
        <CaptchaField ref="captcha" :disabled="busy" />
        <div class="auth-collapsible" :class="{ 'is-collapsed': !(register || emailLogin) }">
          <div class="auth-collapsible-inner">
            <button
              type="button"
              class="auth-send-code primary"
              :tabindex="register || emailLogin ? 0 : -1"
              :disabled="busy || !captcha?.ready || secondsLeft > 0"
              @click="sendEmailCode"
            >
              {{ secondsLeft ? `${secondsLeft} 秒后重发` : '发送邮箱验证码' }}
            </button>
          </div>
        </div>
        <button class="primary full-width" :disabled="busy || !captcha?.ready">{{ submitLabel }}</button>
      </fieldset>
    </form>
    <div
      class="auth-collapsible"
      :class="{ 'is-collapsed': register || !(providers.loading || providers.error || providers.data?.length) }"
      :aria-hidden="register"
    >
      <div class="auth-collapsible-inner">
        <div class="auth-divider">或使用已绑定的第三方账号</div>
        <ResourceState :resource="providers" />
        <div class="provider-buttons">
          <button
            v-for="provider in providers.data"
            :key="provider.source"
            type="button"
            :tabindex="register ? -1 : 0"
            :disabled="busy"
            @click="authorize(provider)"
          >
            {{ provider.displayName }}
            ↗
          </button>
        </div>
      </div>
    </div>
  </div>
</template>
