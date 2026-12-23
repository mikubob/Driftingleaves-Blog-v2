<script setup>
/**
 * 请求错误提示组件 - 在局部区块或弹窗加载失败时展示错误信息与重试入口
 * 仅在存在非空错误文案时渲染，支持自定义标题与重试按钮文案，广泛复用于列表与详情页。
 */
import AdminIcon from '@/components/common/AdminIcon.vue'

// 组件入参：message 为接口错误说明，title 与 retryLabel 提供默认中文提示文案
defineProps({
  message: String,
  title: { type: String, default: '内容暂不可用' },
  retryLabel: { type: String, default: '重新加载' },
})

// 对外事件：retry 在用户点击重试按钮时触发，由父组件重新发起请求
defineEmits(['retry'])
</script>

<template>
  <section v-if="message" class="request-error" role="alert">
    <span class="request-error-icon"><AdminIcon name="document" /></span>
    <h2>{{ title }}</h2>
    <p>{{ message }}</p>
    <el-button type="primary" @click="$emit('retry')">
      <AdminIcon name="refresh" />{{ retryLabel }}
    </el-button>
  </section>
</template>

<style scoped>
.request-error {
  width: min(100%, 500px);
  margin: 32px auto;
  padding: 32px 24px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 20px;
  background: var(--el-bg-color);
  box-shadow: 0 8px 28px rgb(0 0 0 / 5%);
  text-align: center;
}
.request-error-icon {
  display: inline-grid;
  width: 48px;
  height: 48px;
  place-items: center;
  border-radius: 12px;
  background: var(--el-fill-color-light);
  color: var(--el-text-color-secondary);
  font-size: 24px;
}
.request-error h2 { margin: 16px 0 8px; font-size: 22px; }
.request-error p {
  margin: 0 0 24px;
  color: var(--el-text-color-secondary);
  font-size: 14px;
  line-height: 1.7;
  overflow-wrap: anywhere;
}
.request-error .el-button { min-height: 44px; }
@supports (corner-shape: squircle) {
  .request-error, .request-error-icon { corner-shape: squircle; }
}
</style>
