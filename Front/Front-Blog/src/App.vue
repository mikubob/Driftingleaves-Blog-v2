<script setup>
/**
 * 博客应用根组件 - 挂载主题状态、Element Plus 中文环境与全局请求异常兜底视图
 * 负责在应用启动时初始化明暗主题，并接管未恢复的网络/接口异常页面展示。
 */
import RequestFailure from '@/components/common/RequestFailure.vue'
import { setRequestFailureHandler } from '@/utils/request.js'
import { onBeforeUnmount, ref } from 'vue'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { useThemeStore } from '@/stores/modules/theme.js'

// 初始化全局主题状态，确保首屏渲染前同步明暗主题类名
useThemeStore()

// 全局请求异常状态，触发后切换为异常兜底页面
const requestFailure = ref(null)
setRequestFailureHandler((error) => {
  requestFailure.value ??= error
})

// 根组件卸载前清理全局请求异常回调，避免残留引用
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
