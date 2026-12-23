<script setup>
/**
 * 内容加载失败卡片组件 - 展示页面级数据读取异常并按场景提供返回列表或重试按钮
 * 传入 returnTo 时展示返回链接（如文章不存在），否则触发 retry 事件交由父页面重试加载。
 */

// 组件入参：错误标题、详细描述与可选的返回目标路由对象
defineProps({ title: String, description: String, returnTo: Object })

// 组件事件：点击重试按钮时通知父组件重新发起请求
defineEmits(['retry'])
</script>

<template>
  <section class="load-failure" :aria-label="title">
    <span class="load-failure-icon" aria-hidden="true">
      <i class="iconfont icon-guidang" />
    </span>
    <div role="status">
      <h2>{{ title }}</h2>
      <p>{{ description }}</p>
    </div>
    <router-link v-if="returnTo" :to="returnTo" class="load-failure-action">
      <i class="iconfont icon-arrow-left" aria-hidden="true" />
      返回文章列表
    </router-link>
    <button v-else type="button" class="load-failure-action" @click="$emit('retry')">重试</button>
  </section>
</template>

<style scoped>
.load-failure {
  width: min(100% - 32px, 500px);
  margin: clamp(20px, 4vh, 48px) auto 48px;
  padding: clamp(24px, 6vw, 40px);
  border: 1px solid var(--blog-border-light);
  border-radius: 20px;
  background: var(--blog-card);
  box-shadow: 0 8px 28px rgb(0 0 0 / 5%);
  text-align: center;
}

.load-failure-icon {
  display: inline-grid;
  width: 48px;
  height: 48px;
  place-items: center;
  border-radius: 12px;
  background: var(--blog-hover);
  color: var(--blog-text2);
}

.load-failure-icon .iconfont {
  font-size: 22px;
}

.load-failure h2 {
  margin: 16px 0 6px;
  color: var(--blog-text);
  font-size: clamp(22px, 4vw, 28px);
  line-height: 1.35;
}

.load-failure p {
  margin: 0;
  color: var(--blog-text2);
  font-size: 14px;
}

.load-failure-action {
  display: inline-flex;
  min-height: 44px;
  align-items: center;
  justify-content: center;
  gap: 8px;
  margin-top: 24px;
  padding: 8px 18px;
  border: 0;
  border-radius: 10px;
  background: var(--blog-text);
  color: var(--blog-card);
  font: inherit;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.2s, transform 0.2s;
}

.load-failure-action:hover {
  background: var(--blog-text2);
}

.load-failure-action:active {
  transform: scale(0.96);
}

@supports (corner-shape: squircle) {
  .load-failure,
  .load-failure-icon,
  .load-failure-action {
    corner-shape: squircle;
  }
}
</style>
