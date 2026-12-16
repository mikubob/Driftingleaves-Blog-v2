<script setup>
import * as authApi from '@/api/auth.js'
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { firstPage, registerMenuRoutes } from '@/router/index.js'
import { acceptSession } from '@/stores/session.js'
import { mobileAuthorizationPath, readMobileAuthorization } from '@/utils/mobile-authorization.js'

const router = useRouter()
const message = ref('正在完成授权…')
const failed = ref(false)

onMounted(async () => {
  // 1. 读取票据后立即清除地址栏中的临时参数。
  const result = new URLSearchParams(location.hash.slice(1))
  const ticket = result.get('ticket')
  const operation = result.get('operation')
  history.replaceState(history.state, '', location.pathname)
  if (!ticket || !/^[A-Za-z0-9_-]{43}$/.test(ticket)) {
    failed.value = true
    message.value = result.get('error') === 'OAUTH_NOT_BOUND'
      ? '该第三方账号尚未绑定，请先登录本站并在个人资料中绑定。'
      : '第三方授权未完成，请重新发起。'
    return
  }
  // 2. 绑定票据只交还发起绑定的同源窗口。
  if (operation === 'BIND' && window.opener) {
    window.opener.postMessage({ type: 'drifting-leaves-oauth', ticket }, location.origin)
    message.value = '授权结果已交回原页面，可以关闭此窗口。'
    window.close()
    return
  }
  if (operation !== 'LOGIN') {
    failed.value = true
    message.value = '绑定页面已关闭，请回到后台检查绑定列表。'
    return
  }
  try {
    // 3. 登录票据兑换成功后核验账号并恢复菜单。
    const { data } = await authApi.exchange(ticket)
    if (data?.operation !== 'LOGIN') {
      throw new Error('授权结果与登录流程不匹配。')
    }
    await acceptSession(data.session)
    registerMenuRoutes()
    await router.replace(readMobileAuthorization() ? mobileAuthorizationPath : firstPage())
  } catch (failure) {
    failed.value = true
    message.value = failure.message
  }
})
</script>

<template>
  <main class="center-page">
    <el-result :icon="failed ? 'error' : 'info'" title="第三方授权" :sub-title="message">
      <template #extra>
        <router-link to="/login"><el-button>返回登录</el-button></router-link>
      </template>
    </el-result>
  </main>
</template>
