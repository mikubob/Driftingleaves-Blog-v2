<script setup>
import * as authApi from '@/api/auth.js'
import AccountEmailField from '@/components/form/AccountEmailField.vue'
import DisplayImageField from '@/components/form/DisplayImageField.vue'
import { onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { session, sessionRevoked } from '@/stores/session.js'
import { nullable, validatePassword } from '@/utils/form.js'
import { useOAuthBinding } from '@/composables/useOAuthBinding.js'
import RequestError from '@/components/common/RequestError.vue'

const loading = ref(false)
const saving = ref(false)
const uploading = ref(false)
const error = ref('')
const revision = ref('')
const bindings = ref([])
const providers = ref([])
const { bind, bindingBusy } = useOAuthBinding(() => session.user?.userId, async () => {
  ElMessage.success('第三方账号已绑定')
  bindings.value = (await authApi.getBindings()).data
})
const form = reactive({ nickname: '', email: '', emailCode: '', avatar: '', intro: '' })
const password = reactive({ currentPassword: '', newPassword: '', confirmPassword: '' })

/**
 * 加载账号资料、绑定信息和可用平台。
 * @returns {Promise<void>}
 */
async function load() {
  loading.value = true
  error.value = ''
  try {
    // 1. 并行获取资料、已有绑定和可选平台。
    const [me, bindingResult, providerResult] = await Promise.all([
      authApi.getCurrentUser(),
      authApi.getBindings(),
      authApi.getProviders(),
    ])
    session.user = me.data
    // 2. 保留资料版本供编辑时校验并回填账号信息。
    revision.value = me.revision
    Object.assign(form, {
      nickname: me.data.nickname,
      email: me.data.email || '',
      emailCode: '',
      avatar: me.data.avatar || '',
      intro: me.data.intro || '',
    })
    bindings.value = bindingResult.data
    providers.value = providerResult.data
  } catch (failure) {
    error.value = failure.message
  } finally {
    loading.value = false
  }
}

/**
 * 保存当前账号资料。
 * @returns {Promise<void>}
 */
async function saveProfile() {
  if (saving.value || uploading.value) {
    return
  }
  saving.value = true
  try {
    // 1. 随编辑字段提交加载时取得的版本。
    const result = await authApi.updateProfile({
      nickname: form.nickname,
      email: nullable(form.email),
      emailCode: form.emailCode || undefined,
      avatar: nullable(form.avatar),
      intro: nullable(form.intro),
    }, revision.value)
    session.user = result.data
    // 2. 用保存响应中的版本继续编辑。
    revision.value = result.revision
    form.email = result.data.email || ''
    form.emailCode = ''
    ElMessage.success('个人资料已保存')
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    saving.value = false
  }
}

/**
 * 修改或清除登录密码。
 * @param {boolean} [clear] 是否清除密码
 * @returns {Promise<void>}
 */
async function changePassword(clear = false) {
  if (
    !clear &&
    (!validatePassword(password.newPassword) || password.newPassword !== password.confirmPassword)
  ) {
    ElMessage.error('新密码须为 8–64 个字符且 UTF-8 不超过 72 字节，两次输入须一致。')
    return
  }
  try {
    // 1. 确认密码变更带来的登录影响。
    await ElMessageBox.confirm(
      clear ? '清除密码后无法登录后台；需先通过前台第三方登录重新设置密码，确认继续？' : '修改密码后需要重新登录，确认继续？',
      '账号安全',
      { confirmButtonText: '确认', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  saving.value = true
  try {
    // 2. 根据是否清除密码及原密码状态组装请求。
    const body = clear
      ? { currentPassword: password.currentPassword }
      : { newPassword: password.newPassword }
    if (!clear && session.user.hasPassword) {
      body.currentPassword = password.currentPassword
    }
    await authApi.changePassword(clear, body)
    Object.assign(password, { currentPassword: '', newPassword: '', confirmPassword: '' })
    sessionRevoked()
    ElMessage.success('安全设置已更新，请重新登录')
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    saving.value = false
  }
}

/**
 * 解除指定平台的账号绑定。
 * @param {string} source 第三方平台标识
 * @returns {Promise<void>}
 */
async function unbind(source) {
  try {
    // 1. 先确认解绑对后续登录的影响。
    await ElMessageBox.confirm(
      '解绑成功后需要重新登录，且账号必须保留一种可用登录方式。',
      '解除绑定',
      { confirmButtonText: '解绑', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  saving.value = true
  try {
    // 2. 服务端解绑成功后再刷新页面资料。
    await authApi.unbind(source)
    sessionRevoked()
    ElMessage.success('已解除绑定，请重新登录')
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    saving.value = false
  }
}

onMounted(load)
onBeforeUnmount(() => {
  Object.assign(password, { currentPassword: '', newPassword: '', confirmPassword: '' })
})
</script>

<template>
  <section v-loading="loading">
    <div class="page-header">
      <div>
        <h1>个人资料与安全</h1>
      </div>
    </div>
    <RequestError :message="error" @retry="load" />
    <div v-if="!error" class="settings-grid">
      <el-card shadow="never">
        <template #header><h2>个人资料</h2></template>
        <form class="edit-form" @submit.prevent="saveProfile">
          <label>
            用户名
            <el-input :model-value="session.user?.username" disabled />
          </label>
          <label>
            昵称
            <el-input v-model="form.nickname" required maxlength="64" />
          </label>
          <AccountEmailField
            v-model="form.email"
            v-model:code="form.emailCode"
            :current-email="session.user?.email || ''"
            :code-path="authApi.emailCodePath"
            :disabled="saving"
          />
          <DisplayImageField
            usage="AVATAR"
            v-model="form.avatar"
            v-model:uploading="uploading"
            label="头像地址"
            :disabled="saving"
          />
          <label>
            个人简介
            <el-input v-model="form.intro" type="textarea" :rows="4" maxlength="500" />
          </label>
          <el-button type="primary" native-type="submit" :loading="saving" :disabled="uploading">保存资料</el-button>
        </form>
      </el-card>
      <div class="settings-stack">
        <el-card shadow="never">
          <template #header><h2>本站密码</h2></template>
          <form class="edit-form" @submit.prevent="changePassword(false)">
            <label v-if="session.user?.hasPassword">
              当前密码
              <el-input
                v-model="password.currentPassword"
                type="password"
                show-password
                autocomplete="current-password"
                required
              />
            </label>
            <label>
              新密码
              <el-input
                v-model="password.newPassword"
                type="password"
                show-password
                autocomplete="new-password"
                required
              />
            </label>
            <label>
              确认新密码
              <el-input
                v-model="password.confirmPassword"
                type="password"
                show-password
                autocomplete="new-password"
                required
              />
            </label>
            <div class="header-actions">
              <el-button type="primary" native-type="submit" :loading="saving">
                {{ session.user?.hasPassword ? '修改密码' : '设置密码' }}
              </el-button>
              <el-button
                type="danger"
                v-if="session.user?.hasPassword"
                :disabled="saving"
                @click="changePassword(true)"
              >
                清除密码
              </el-button>
            </div>
          </form>
        </el-card>
        <el-card shadow="never">
          <template #header><h2>第三方账号</h2></template>
          <p class="muted-text">绑定等敏感操作要求最近 300 秒内认证，超时请退出并重新登录。</p>
          <div v-for="provider in providers" :key="provider.source" class="binding-row">
            <strong>{{ provider.displayName }}</strong>
            <el-button
              v-if="bindings.some((binding) => binding.source === provider.source)"
              type="danger"
              :disabled="saving || bindingBusy"
              @click="unbind(provider.source)"
            >
              解除绑定
            </el-button>
            <el-button type="primary" v-else :disabled="saving" :loading="bindingBusy" @click="bind(provider)">
              绑定账号
            </el-button>
          </div>
          <el-empty v-if="!providers.length" description="暂无可用的第三方平台" :image-size="60" />
        </el-card>
      </div>
    </div>
  </section>
</template>
