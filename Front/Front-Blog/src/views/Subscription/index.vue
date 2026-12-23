<script setup>
/**
 * 邮件订阅确认与退订
 * 从地址中取出票据后立即清除地址栏参数，仅在可重试的失败后保留票据。
 */
import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { confirmSubscription, unsubscribeByTicket } from '@/api/subscription.js'

const route = useRoute()
const confirm = route.params.action === 'confirm'
let ticket = new URLSearchParams(location.search).get('ticket')?.trim() || ''
history.replaceState(history.state, '', location.pathname)

const valid = Boolean(ticket) && ticket.length <= 512
const status = ref(valid ? 'loading' : 'invalid')
const errorMessage = ref('')
const canRetry = ref(false)

/**
 * 使用邮件中的票据直接完成确认订阅或退订，无需登录。
 * @returns {Promise<void>}
 */
async function submit() {
  if (!ticket || status.value === 'success') {
    return
  }
  status.value = 'loading'
  errorMessage.value = ''
  canRetry.value = false
  try {
    const action = confirm ? confirmSubscription : unsubscribeByTicket
    await action(ticket)
    status.value = 'success'
    ticket = ''
  } catch (failure) {
    status.value = 'error'
    errorMessage.value = failure.message || (confirm ? '订阅确认失败，请稍后重试。' : '取消订阅失败，请稍后重试。')
    // 票据失效或已被消费时直接清空，网络或服务暂时不可用时允许重试。
    if (failure.code === 'SUBSCRIPTION_TICKET_INVALID' || failure.status === 400) {
      ticket = ''
    } else {
      canRetry.value = true
    }
  }
}

onMounted(() => {
  if (valid) {
    void submit()
  }
})
</script>

<template>
  <section class="panel auth-panel">
    <h2>{{ confirm ? '确认邮件订阅' : '取消邮件订阅' }}</h2>
    <p v-if="status === 'invalid'" class="error-text" role="alert">
      链接缺少有效票据，请重新打开完整邮件链接。
    </p>
    <p v-else-if="status === 'loading'" class="muted" role="status">
      {{ confirm ? '正在确认邮件订阅…' : '正在取消邮件订阅…' }}
    </p>
    <p v-else-if="status === 'success'" class="success-text" role="status">
      {{ confirm ? '邮箱验证成功，已开启邮件订阅。' : '已取消邮件订阅。' }}
    </p>
    <template v-else>
      <p class="error-text" role="alert">{{ errorMessage }}</p>
      <button v-if="canRetry" type="button" class="primary" @click="submit">重试</button>
    </template>
    <p>
      <router-link to="/" class="text-button">返回首页 →</router-link>
      <router-link to="/account" class="text-button">个人中心 →</router-link>
    </p>
  </section>
</template>
