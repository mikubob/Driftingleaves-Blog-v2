<script setup>
/**
 * 账号邮件订阅管理卡片组件 - 展示当前登录用户的邮件订阅状态并支持申请订阅、重发确认信与退订
 * 同时提供站点 RSS 订阅源直达入口，并在账号或邮箱切换时自动重新拉取订阅记录。
 */
import { computed, ref } from 'vue'
import { getSubscription, subscribe, cancelSubscription } from '@/api/subscription.js'
import { rssFeedUrl } from '@/api/site.js'
import { can, session } from '@/stores/session.js'
import { useResource } from '@/composables/useResource.js'
import ResourceState from '@/components/common/ResourceState.vue'

// 当前账号规范化邮箱、提交锁与邮件订阅状态资源
const email = computed(() => session.user?.email?.trim().toLowerCase() || '')
const busy = ref(false)
const subscription = useResource([() => session.user?.userId, email], async (signal) => {
  if (!session.user) {
    return null
  }
  const { data } = await getSubscription(signal)
  return data
})

// 申请/重发订阅按钮文案
const submitLabel = computed(() => {
  if (busy.value) {
    return '处理中…'
  }
  return subscription.data?.status === 0 ? '重发确认邮件' : '申请订阅'
})

/**
 * 提交新的邮件订阅申请或取消当前邮件订阅
 * 执行前后校验账号与邮箱快照，防止请求返回期间账号切换导致串写状态。
 *
 * @param {boolean} [cancel=false] 为 true 时执行退订，否则执行订阅或重发确认邮件
 * @returns {Promise<void>}
 */
async function update(cancel = false) {
  if (busy.value || !session.user || subscription.loading || subscription.error) {
    return
  }
  // 1. 记录发起请求时的用户与邮箱快照并加锁
  const userId = session.user.userId
  const requestedEmail = email.value
  busy.value = true
  try {
    // 2. 调用订阅或退订接口，校验返回时当前登录上下文未发生变化
    const { data } = await (cancel ? cancelSubscription() : subscribe(requestedEmail))
    if (session.user?.userId !== userId || email.value !== requestedEmail) {
      return
    }
    // 3. 更新本地订阅状态并按最新状态提示用户，退订后再重新核验服务端状态
    subscription.data = data
    if (cancel) {
      ElMessage.success('已取消邮件订阅。')
    } else if (data.status === 1) {
      ElMessage.success('当前邮箱已订阅。')
    } else {
      ElMessage.success('确认邮件已发送，请点击邮件中的链接直接确认订阅。')
    }
    if (cancel) {
      await subscription.reload()
    }
  } catch (failure) {
    if (session.user?.userId === userId && email.value === requestedEmail) {
      ElMessage.error(failure.message)
    }
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <section class="bento-card account-sub-card">
    <div class="bento-card-head">
      <h2 class="bento-card-title">邮件订阅</h2>
      <span
        v-if="subscription.data"
        :class="[
          'status-pill',
          subscription.data.status === 1
            ? 'pill-success'
            : subscription.data.status === 0
              ? 'pill-warning'
              : 'pill-neutral',
        ]"
      >
        {{ ['等待邮箱验证', '已订阅', '已退订'][subscription.data.status] }}
      </span>
    </div>
    <ResourceState :resource="subscription" />
    <template v-if="!subscription.loading && !subscription.error">
      <div class="sub-compact-body">
        <div class="sub-compact-row">
          <span class="sub-email-text">
            {{ email || '请先在个人资料中设置账号邮箱' }}
          </span>
          <div class="sub-compact-actions">
            <a :href="rssFeedUrl" target="_blank" rel="noopener noreferrer" class="text-button">RSS ↗</a>
            <button
              v-if="can('blog:rss:subscribe')"
              type="button"
              class="primary"
              :disabled="busy || !email"
              @click="update(false)"
            >
              {{ submitLabel }}
            </button>
            <button
              v-if="can('blog:rss:unsubscribe') && subscription.data && subscription.data.status !== 2"
              type="button"
              :disabled="busy"
              @click="update(true)"
            >
              取消订阅
            </button>
          </div>
        </div>
        <p v-if="email && subscription.data?.status === 2 && subscription.data.email !== email" class="muted" role="status">
          邮箱已更换，请重新订阅。
        </p>
        <p v-if="!can('blog:rss:subscribe') && !can('blog:rss:unsubscribe')" class="muted">
          当前账号没有管理邮件订阅的权限。
        </p>
      </div>
    </template>
  </section>
</template>
