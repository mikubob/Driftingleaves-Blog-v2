<script setup>
/**
 * 全屏请求异常与 404 兜底组件 - 展示严重请求错误状态或路由未命中提示
 * 当未传入 error 对象时自动降级展示 404 页面不存在视图，并同步更新浏览器标签页标题。
 */
import { onMounted } from 'vue'

// 组件入参：可选的全局异常对象，缺失时按 404 页面处理
const props = defineProps({ error: Error })

// 兜底页面主标题文案
const title = props.error ? '请求失败' : '页面不存在'

// 挂载后同步更新文档标题，便于用户辨识当前异常状态
onMounted(() => {
  document.title = props.error ? title : `404 - ${title}`
})
</script>

<template>
  <main class="error-page" role="alert">
    <div class="error-content">
      <h1 class="error-code">{{ error ? error.status ?? '!' : '404' }}</h1>
      <p class="error-title">{{ title }}</p>
      <p class="error-desc">{{ error?.message ?? '你访问的页面已经走丢了' }}</p>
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
