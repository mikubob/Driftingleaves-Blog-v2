<script setup>
/**
 * 第三方账号绑定管理组件 - 展示站点已启用的 OAuth 平台及当前账号绑定状态
 * 负责拉取平台与绑定映射、发起弹窗绑定授权以及二次确认后的解绑退出流程。
 */
import { ref, watch } from 'vue'
import { getOAuthProviders, getOAuthBindings, unbindOAuth } from '@/api/auth.js'
import { session, sessionRevoked } from '@/stores/session.js'
import { useOAuthPopup } from '@/composables/useOAuthPopup.js'
import { useResource } from '@/composables/useResource.js'
import ResourceState from '@/components/common/ResourceState.vue'

// 操作锁、待二次确认解绑的平台标识及 OAuth 弹窗控制器
const busy = ref(false)
const confirmingUnbind = ref('')
const popup = useOAuthPopup()

// 账号切换或退出时同步取消进行中的授权弹窗并清空解绑确认态
watch(() => session.user?.userId, () => {
  popup.cancel()
  confirmingUnbind.value = ''
}, { flush: 'sync' })

// 合并加载站点支持的第三方平台与当前用户的已绑定列表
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

/**
 * 通过独立弹窗为当前账号绑定指定第三方平台
 * 仅接受当前登录账号发起并完成的授权，用户主动关闭弹窗时不提示成功。
 *
 * @param {string} source 第三方平台标识
 * @returns {Promise<void>}
 */
async function bind(source) {
  if (busy.value || !session.user) {
    return
  }
  busy.value = true
  try {
    // 1. 打开 OAuth 绑定授权弹窗并等待授权结果
    const result = await popup.open(source, 'BIND')
    if (!result) {
      return
    }
    // 2. 授权成功后提示用户并刷新平台绑定状态列表
    ElMessage.success('第三方账号已绑定，下次可直接使用此平台登录。')
    await platforms.reload()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    busy.value = false
  }
}

/**
 * 解除指定第三方账号的绑定关系并撤销当前登录会话
 * 为保障账号安全，解绑成功后强制退出登录态，要求用户重新认证。
 *
 * @param {string} source 第三方平台标识
 * @returns {Promise<void>}
 */
async function unbind(source) {
  if (busy.value || !session.user || confirmingUnbind.value !== source) {
    return
  }
  busy.value = true
  try {
    // 1. 调用后端接口解除绑定
    await unbindOAuth(source)
    // 2. 清空确认态并触发本地会话失效处理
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
