<script setup>
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import RequestFailure from '@/components/common/RequestFailure.vue'
import { setRequestFailureHandler } from '@/utils/requestFailure.mjs'
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { session } from '@/stores/session.js'
import router from '@/router/index.js'

watch(
  () => session.ready,
  (ready, previous) => {
    if (previous && !ready) {
      router.replace('/login')
    }
  },
)
onMounted(() => {
  try {
    if (window.sessionStorage.getItem('dl-admin-account-changed') === '1') {
      window.sessionStorage.removeItem('dl-admin-account-changed')
      ElMessage.warning('登录状态已变化，请核对当前账号后重新确认操作。')
    }
  } catch {
    // 浏览器禁用存储时不影响会话核验。
  }
})

const requestFailure = ref(null)
setRequestFailureHandler((error) => {
  requestFailure.value ??= error
})
onBeforeUnmount(() => setRequestFailureHandler())
</script>

<template>
  <RequestFailure v-if="requestFailure" :error="requestFailure" />
  <ElConfigProvider v-else :locale="zhCn">
    <router-view />
  </ElConfigProvider>
</template>
