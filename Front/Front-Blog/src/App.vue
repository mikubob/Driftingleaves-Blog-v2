<script setup>
import RequestFailure from '@/components/common/RequestFailure.vue'
import { setRequestFailureHandler } from '@/utils/requestFailure.mjs'
import { onBeforeUnmount, ref } from 'vue'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { useThemeStore } from '@/stores/modules/theme.js'
useThemeStore()
const requestFailure = ref(null)
setRequestFailureHandler((error) => {
  requestFailure.value ??= error
})
onBeforeUnmount(() => setRequestFailureHandler())
</script>

<template>
  <RequestFailure v-if="requestFailure" :error="requestFailure" />
  <div v-else>
    <!-- 一级路由入口 -->
    <el-config-provider :locale="zhCn">
      <router-view />
    </el-config-provider>
  </div>
</template>

<style scoped></style>
