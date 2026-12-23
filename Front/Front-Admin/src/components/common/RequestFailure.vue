<script setup>
/**
 * 全页错误视图组件 - 承接路由异常请求失败与 404 页面不存在兜底展示
 * 当路由传入错误对象时展示状态码与错误说明，否则按 404 页面渲染并同步更新浏览器标题。
 */
import { onMounted } from 'vue'

// 组件入参：error 为可选的请求异常对象，缺失时按 404 处理
const props = defineProps({ error: Error })

// 根据是否传入错误对象确定页面主标题
const title = props.error ? '请求失败' : '页面不存在'

onMounted(() => {
  // 挂载后同步设置浏览器标签页标题，便于用户识别当前异常状态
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
  background: var(--admin-bg);
}
.error-content {
  text-align: center;
  padding: 40px 24px;
}
.error-code {
  font-size: 120px;
  font-weight: 900;
  color: var(--admin-text);
  margin: 0;
  line-height: 1;
  letter-spacing: -4px;
}
.error-title {
  font-size: 20px;
  font-weight: 600;
  color: var(--admin-text);
  margin: 16px 0 8px;
}
.error-desc {
  font-size: 14px;
  color: var(--admin-text-3);
  margin: 0 0 32px;
}
.error-btn {
  display: inline-block;
  padding: 10px 32px;
  font-size: 14px;
  color: var(--admin-bg);
  background: var(--admin-text);
  border-radius: 6px;
  text-decoration: none;
  font-weight: 500;
  transition: background 0.2s;
}
.error-btn:focus-visible {
  outline: 2px solid var(--admin-text);
  outline-offset: 3px;
}
.error-btn:hover {
  background: var(--admin-text-2);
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
