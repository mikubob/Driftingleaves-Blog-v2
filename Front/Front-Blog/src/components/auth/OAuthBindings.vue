<script setup>
import { ref, watch } from 'vue'
import { getOAuthProviders, getOAuthBindings, unbindOAuth } from '@/api/auth.js'
import { session, sessionRevoked } from '@/stores/session.js'
import { useOAuthPopup } from '@/composables/useOAuthPopup.js'
import { useResource } from '@/composables/useResource.js'
import ResourceState from '@/components/common/ResourceState.vue'

const busy = ref(false)
const confirmingUnbind = ref('')
const popup = useOAuthPopup()
watch(() => session.user?.userId, () => {
  popup.cancel()
  confirmingUnbind.value = ''
}, { flush: 'sync' })
const platforms = useResource(() => session.user?.userId, async (signal) => {
  if (!session.user) {
    return null
  }
  const [providers, bindings] = await Promise.all([
    getOAuthProviders(signal),
    getOAuthBindings(signal),
  ])
  return providers.data.map((provider) => ({
    ...provider, bound: bindings.data.some((binding) => binding.source === provider.source),
  }))
})

/** 绑定仅接受当前账号发起的授权，关闭弹窗时不显示成功。 */
async function bind(source) {
  if (busy.value || !session.user) {
    return
  }
  busy.value = true
  try {
    const result = await popup.open(source, 'BIND')
    if (!result) {
      return
    }
    ElMessage.success('第三方账号已绑定，下次可直接使用此平台登录。')
    await platforms.reload()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    busy.value = false
  }
}

/**
 * 解除第三方账号绑定并刷新列表。
 * @param {string} source 平台标识
 * @returns {Promise<void>}
 */
async function unbind(source) {
  if (busy.value || !session.user || confirmingUnbind.value !== source) {
    return
  }
  busy.value = true
  try {
    await unbindOAuth(source)
    confirmingUnbind.value = ''
    sessionRevoked()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <section class="bento-card account-oauth-card">
    <div class="bento-card-head">
      <div class="bento-card-title-wrap">
        <h2 class="bento-card-title">账号与安全</h2>
        <span
          class="info-tip"
          tabindex="0"
          role="note"
          aria-label="请在登录后五分钟内操作；解绑成功后需要重新登录。"
          data-tip="请在登录后五分钟内操作；解绑成功后需要重新登录。"
        >?</span>
      </div>
      <slot name="header-action" />
    </div>
    <ResourceState :resource="platforms" />
    <div v-if="platforms.data?.length" class="bento-compact-list">
      <div v-for="provider in platforms.data" :key="provider.source" class="bento-compact-item">
        <div class="bento-compact-row">
          <span class="bento-provider-name">
            {{ provider.displayName }}
            <span :class="['status-pill', provider.bound ? 'pill-success' : 'pill-neutral']">
              {{ provider.bound ? '已绑定' : '未绑定' }}
            </span>
          </span>
          <button
            v-if="provider.bound"
            type="button"
            :disabled="busy"
            @click="confirmingUnbind = confirmingUnbind === provider.source ? '' : provider.source"
          >
            解除绑定
          </button>
          <button v-else type="button" class="primary" :disabled="busy" @click="bind(provider.source)">绑定账号</button>
        </div>
        <div v-if="confirmingUnbind === provider.source" class="inline-confirm" role="group" aria-label="确认解除绑定">
          <span>确认解除 {{ provider.displayName }} 绑定？解绑后将退出当前登录状态。</span>
          <div class="confirm-actions">
            <button type="button" :disabled="busy" @click="unbind(provider.source)">确认解绑</button>
            <button type="button" :disabled="busy" @click="confirmingUnbind = ''">取消</button>
          </div>
        </div>
      </div>
    </div>
    <p v-if="platforms.data && !platforms.data.length" class="muted">本站暂未启用第三方平台。</p>
  </section>
</template>
