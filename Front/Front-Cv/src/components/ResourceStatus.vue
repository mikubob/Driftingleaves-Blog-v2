<script setup>
/**
 * 简历区块加载状态
 * 播报加载进度，失败时提供当前区块的重试入口。
 */

defineProps({
  label: { type: String, required: true },
  resource: { type: Object, required: true }
})
defineEmits(['retry'])
</script>

<template>
  <p v-if="resource.loading" class="sr-only" role="status">正在加载{{ label }}…</p>
  <div v-else-if="resource.error" class="error-message" role="alert">
    <p>{{ label }}加载失败：{{ resource.error }}</p>
    <button type="button" @click="$emit('retry')">重新加载{{ label }}</button>
  </div>
</template>
