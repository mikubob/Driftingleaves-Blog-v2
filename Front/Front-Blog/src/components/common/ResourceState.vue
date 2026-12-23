<script setup>
/**
 * 异步资源状态指示组件 - 统一渲染 useResource 对象的加载中提示与错误重试区域
 * 接收包含 loading、error 与 reload 方法的资源对象，供各业务卡片复用。
 */

// 组件入参：由 useResource 返回的响应式资源状态对象
defineProps({ resource: { type: Object, required: true } })
</script>

<template>
  <div v-if="resource.loading" class="loading-state" role="status">
    <span class="spinner"></span>
    正在载入…
  </div>
  <div v-else-if="resource.error" class="error-state" role="alert">
    <p>{{ resource.error }}</p>
    <button type="button" class="text-button" @click="resource.reload">重新加载 ↻</button>
  </div>
</template>
