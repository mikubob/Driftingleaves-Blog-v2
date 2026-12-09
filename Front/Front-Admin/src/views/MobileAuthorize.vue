<script setup>
/** 为手机管理端发起第三方账号绑定。 */
import { ElButton, ElCard } from 'element-plus'
import 'element-plus/es/components/button/style/css'
import 'element-plus/es/components/card/style/css'
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { request } from '../api.js'
import { logout, session } from '../session.js'
import {
  clearMobileAuthorization, mobileAuthorizationPath, mobileCallback, readMobileAuthorization,
} from '../mobile-authorization.js'
import { useOAuthBinding } from '../shared/useOAuthBinding.js'

const route = useRoute()
const router = useRouter()
const flow = readMobileAuthorization(Object.keys(route.query).length ? route.query : undefined)
const user = session.user
const expectedUserId = flow?.userId
const validAccount = !!user && user.userId === expectedUserId
const error = ref('')
const providers = ref([])
const returnLink = ref('')
const cancelLink = flow ? mobileCallback(flow, { cancel: '1' }) : ''

const { bind, bindingBusy } = useOAuthBinding(() => expectedUserId, async (source, userId) => {
  const { data } = await request('/admin/me/oauth-bindings', { expectedUserId })
  if (!data.some((item) => item.source === source)) {
    throw new Error('账号绑定尚未确认，请重试。')
  }
  returnLink.value = mobileCallback(flow, { source, userId })
})

onMounted(async () => {
  // 1. 清理地址栏中的一次性授权查询参数。
  if (!flow) {
    return
  }
  if (Object.keys(route.query).length) {
    await router.replace(mobileAuthorizationPath)
  }
  if (!validAccount) {
    return
  }

  // 2. 绑定流程下加载尚未绑定的第三方登录平台列表。
  try {
    const [{ data: available }, { data: bound }] = await Promise.all([
      request('/admin/auth/oauth/providers', { expectedUserId: null }),
      request('/admin/me/oauth-bindings', { expectedUserId }),
    ])
    providers.value = available.filter((provider) => !bound.some((item) => item.source === provider.source))
  } catch (failure) {
    error.value = failure.message
  }
})

/** 退出当前网页后台会话并跳转登录页，便于切换账号或重新认证。 */
async function switchAccount() {
  error.value = ''
  try {
    if (session.ready) {
      await logout()
    }
    await router.replace('/login')
  } catch (failure) {
    error.value = failure.message
  }
}
</script>

<template>
  <main class="center-page">
    <el-card class="mobile-authorization">
      <h1>绑定第三方账号</h1>
      <p v-if="!flow">授权已失效，请在 Android 管理端重新发起。</p>
      <template v-else>
        <p v-if="user">当前网页账号 {{ user.nickname || user.username }}（@{{ user.username }}）</p>
        <p v-if="!validAccount">
          请使用与手机端相同的后台账号，并在重新登录后的五分钟内完成绑定。
        </p>
        <p v-if="error" role="alert">{{ error }}</p>
        <a v-if="returnLink" class="el-button el-button--primary" :href="returnLink"
          @click="clearMobileAuthorization">返回 Android 管理端</a>
        <template v-else>
          <div v-if="validAccount" class="authorization-actions">
            <el-button v-for="provider in providers" :key="provider.source" :loading="bindingBusy"
              @click="bind(provider)">绑定 {{ provider.displayName }}</el-button>
          </div>
          <el-button :disabled="bindingBusy" @click="switchAccount">
            {{ user ? '切换或重新登录账号' : '登录管理后台' }}
          </el-button>
          <a :href="cancelLink" class="el-button" @click="clearMobileAuthorization">取消并返回 App</a>
        </template>
      </template>
    </el-card>
  </main>
</template>

<style scoped>
.mobile-authorization {
  width: min(100%, 32rem);
}

.authorization-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
  margin-bottom: 1rem;
}
</style>
