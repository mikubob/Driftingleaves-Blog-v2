<script setup>
/**
 * 页面未找到
 * 为无法匹配的地址提供返回首页的入口。
 */
import { onMounted } from 'vue'

onMounted(() => {
  document.title = '404 - 页面不存在'
})
</script>

<template>
  <div class="error-page">
    <div class="error-content">
      <h1 class="error-code">404</h1>
      <p class="error-title">页面不存在</p>
      <p class="error-desc">你访问的页面已经走丢了</p>
      <router-link to="/" class="error-btn">返回首页</router-link>
    </div>
  </div>
</template>

<style scoped>
.error-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--blog-bg);
  font-family: var(
    --blog-sans,
    -apple-system,
    BlinkMacSystemFont,
    'Segoe UI',
    Roboto,
    sans-serif
  );
}
.error-content {
  text-align: center;
  padding: 40px 24px;
}
.error-code {
  font-size: 120px;
  font-weight: 900;
  color: var(--blog-text);
  margin: 0;
  line-height: 1;
  letter-spacing: -4px;
}
.error-title {
  font-size: 20px;
  font-weight: 600;
  color: var(--blog-text);
  margin: 16px 0 8px;
}
.error-desc {
  font-size: 14px;
  color: var(--blog-text3);
  margin: 0 0 32px;
}
.error-btn {
  display: inline-block;
  padding: 10px 32px;
  font-size: 14px;
  color: var(--blog-bg);
  background: var(--blog-text);
  border-radius: 6px;
  text-decoration: none;
  font-weight: 500;
  transition: background 0.2s;
}
.error-btn:focus-visible {
  outline: 2px solid var(--blog-text);
  outline-offset: 3px;
}
.error-btn:hover {
  background: var(--blog-text2);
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
