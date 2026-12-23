<script setup>
/**
 * 简历请求失败页
 * 在整页无法加载时展示错误信息和恢复入口。
 */
import { onMounted } from 'vue'

/** 仅由页面的全屏请求失败分支挂载。 */
defineProps({ error: { type: Error, required: true } })
const title = '请求失败'

onMounted(() => {
  document.title = title
})
</script>

<template>
  <main class="error-page" role="alert">
    <div class="error-content">
      <h1 class="error-code">{{ error.status ?? '!' }}</h1>
      <p class="error-title">{{ title }}</p>
      <p class="error-desc">{{ error.message }}</p>
      <a href="/" class="error-btn">返回首页</a>
    </div>
  </main>
</template>

<style scoped>
.error-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--cv-bg);
}
.error-content {
  text-align: center;
  padding: 40px 24px;
}
.error-code {
  font-size: 120px;
  font-weight: 900;
  color: var(--cv-text);
  margin: 0;
  line-height: 1;
  letter-spacing: -4px;
}
.error-title {
  font-size: 20px;
  font-weight: 600;
  color: var(--cv-text);
  margin: 16px 0 8px;
}
.error-desc {
  font-size: 14px;
  color: var(--cv-muted);
  margin: 0 0 32px;
}
.error-btn {
  display: inline-block;
  padding: 10px 32px;
  font-size: 14px;
  color: var(--cv-bg);
  background: var(--cv-text);
  border-radius: 6px;
  text-decoration: none;
  font-weight: 500;
  transition: background 0.2s;
}
.error-btn:focus-visible {
  outline: 2px solid var(--cv-text);
  outline-offset: 3px;
}
.error-btn:hover {
  background: var(--cv-muted);
}

@media (max-width: 480px) {
  .error-code {
    font-size: 80px;
  }
  .error-title {
    font-size: 17px;
  }
}
</style>
