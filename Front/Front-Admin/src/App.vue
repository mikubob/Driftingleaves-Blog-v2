<script setup>
/**
 * 管理端根组件
 * 设置组件库中文环境，登录失效时跳转到登录页，遇到全局请求错误时展示失败页。
 */
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import RequestFailure from '@/components/common/RequestFailure.vue'
import { setRequestFailureHandler } from '@/utils/request.js'
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { session } from '@/stores/session.js'
import router from '@/router/index.js'

// 1. 监听会话从已就绪变为未就绪（如登录过期或退出登录），统一重定向回登录页
watch(
  () => session.ready,
  (ready, previous) => {
    if (previous && !ready) {
      router.replace('/login')
    }
  },
)

// 2. 挂载后检查跨标签页切号写入的一次性标记，提示用户核对当前登录账号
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

/**
 * 全局致命请求异常状态
 * 仅保留首个触发的致命错误，防止连续失败反复覆盖错误提示页面
 */
const requestFailure = ref(null)

// 3. 向请求层注册全局异常承接函数，卸载时解除注册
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
