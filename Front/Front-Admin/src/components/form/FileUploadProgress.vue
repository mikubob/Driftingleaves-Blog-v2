<script setup>
/** 显示当前文件的传输进度。浏览器未提供总字节数时省略百分比。 */
defineProps({
  label: { type: String, required: true },
  percentage: { type: Number, default: null },
})
</script>

<template>
  <div class="file-upload-progress">
    <div class="file-upload-progress-text">
      <span role="status">{{ label }} · {{ percentage === 100 ? '等待服务器确认' : '上传中' }}</span>
      <span v-if="percentage !== null">{{ percentage }}%</span>
    </div>
    <progress :aria-label="label" :value.attr="percentage" max="100" />
  </div>
</template>

<style scoped>
.file-upload-progress {
  display: grid;
  gap: 5px;
  min-width: 0;
  color: var(--el-text-color-regular);
  font-size: 13px;
}

.file-upload-progress-text {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  overflow-wrap: anywhere;
  font-variant-numeric: tabular-nums;
}

progress {
  width: 100%;
  height: 8px;
  accent-color: var(--el-color-primary);
}
</style>
