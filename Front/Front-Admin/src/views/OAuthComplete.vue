<script setup>
/**
 * 第三方 OAuth 授权回调页面 - 承接外部平台授权跳转后的票据回传与会话恢复界面
 * 负责解析地址栏 Hash 中的临时授权票据并立即清理 URL，区分账号绑定（同源 postMessage 回传）与登录兑换（核验会话并注册后台菜单）两条流程。
 */
import * as authApi from '@/api/auth.js'
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { firstPage, registerMenuRoutes } from '@/router/index.js'
import { acceptSession } from '@/stores/session.js'

// 路由实例与回调结果展示状态
const router = useRouter()
const message = ref('正在完成授权…')
const failed = ref(false)

// 页面挂载后立即消费并擦除 URL Hash 中的 OAuth 一次性授权票据
onMounted(async () => {
  // 1. 解析 Hash 票据与操作类型后立即清理地址栏，防止票据滞留浏览器历史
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
  // 2. 绑定流程：将票据通过同源 postMessage 交回发起绑定的父窗口并尝试关闭当前弹窗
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
    // 3. 登录流程：使用一次性票据换取后台会话，核验操作类型后注册菜单并进入默认首页
    const { data } = await authApi.exchange(ticket)
    if (data?.operation !== 'LOGIN') {
      throw new Error('授权结果与登录流程不匹配。')
    }
    await acceptSession(data.session)
    registerMenuRoutes()
    await router.replace(firstPage())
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
