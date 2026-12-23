<script setup>
/**
 * 第三方登录回调
 * 弹窗把票据交给同源的原页面，独立页面自行兑换登录会话。
 */
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { exchangeOAuthTicket } from '@/api/auth.js'
import { acceptSession } from '@/stores/session.js'
const router = useRouter()
const result = new URLSearchParams(location.hash.slice(1))
let ticket = result.get('ticket')
history.replaceState(history.state, '', location.pathname)
const message = ref('正在完成登录，请稍候…')
const failed = ref(false)
const controller = new AbortController()
onBeforeUnmount(() => controller.abort())

onMounted(async () => {
  // 1. 兑换前检查票据长度，缺失时展示授权失败原因。
  if (!ticket || ticket.length > 512) {
    failed.value = true
    message.value = result.get('error') === 'OAUTH_NOT_BOUND'
      ? '此第三方账号尚未绑定。请先使用邮箱注册，再到个人设置绑定后登录。'
      : '缺少有效授权票据，请重新发起登录。'
    return
  }
  // 2. 邮件确认页用登录弹窗保留原页面内存票据，原页面核对来源后兑换。
  if (window.opener) {
    window.opener.postMessage({ type: 'dl-blog-oauth-login', ticket }, location.origin)
    ticket = null
    message.value = '授权已交回原页面，可以关闭此窗口。'
    window.close()
    return
  }
  try {
    // 3. 独立页面自行兑换，只接受登录结果。
    const { data } = await exchangeOAuthTicket(ticket, controller.signal)
    if (data.operation !== 'LOGIN' || !data.session) {
      throw new Error('授权流程不匹配，请重新登录。')
    }
    await acceptSession(data.session)
    if (!controller.signal.aborted) {
      await router.replace('/account')
    }
  } catch (error) {
    failed.value = true
    message.value = error.message
  } finally {
    ticket = null
  }
})
</script>

<template>
  <section class="panel auth-panel">
    <h2>第三方授权</h2>
    <p :role="failed ? 'alert' : 'status'">{{ message }}</p>
    <router-link v-if="failed" to="/login" class="button">重新登录 →</router-link>
  </section>
</template>
