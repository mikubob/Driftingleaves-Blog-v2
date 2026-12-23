<script setup>
/**
 * 文件上传进度条组件 - 展示单文件传输阶段文案与原生进度条
 * 当浏览器未上报总字节数（percentage 为 null）时自动隐藏百分比数字并进入不确定进度态，100% 时提示等待服务器确认。
 */

// 组件入参：label 为当前上传字段或文件说明，percentage 为 0~100 的上传进度（可为空）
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
