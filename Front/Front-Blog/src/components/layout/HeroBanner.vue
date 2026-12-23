<script setup>
/**
 * 页面头图
 * 根据路由区分首页、文章和普通页面，文章信息由详情页提供。
 */
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { useBlogStore } from '@/stores'
import bgcImg from '@/assets/images/bgc.webp'

const route = useRoute()
const blogStore = useBlogStore()

/** 接收页面提供的封面、标题和摘要，摘要按文本展示。 */
const props = defineProps({
  /** 文章封面 (文章详情页传入) */
  coverImage: { type: String, default: '' },
  /** 文章标题 */
  title: { type: String, default: '' },
  /** 文章 meta 信息 */
  meta: { type: String, default: '' }
})

const isHome = computed(() => route.name === 'home')

const siteDescription = computed(() => blogStore.site.description?.trim())
const isArticle = computed(() => route.name === 'article')
const bgImage = computed(() => isArticle.value ? props.coverImage : bgcImg)
</script>

<template>
  <div
    class="hero-banner"
    :class="{ 'has-image': bgImage, 'article-hero': isArticle }"
    :style="bgImage ? { backgroundImage: `url(${bgImage})` } : undefined"
  >
    <div v-if="bgImage" class="hero-overlay" />
    <div class="hero-content">
      <!-- 主页: 显示个人信息 -->
      <template v-if="isHome">
        <h1 class="hero-title">
          {{ blogStore.personalInfo.nickname || blogStore.site.title || 'DriftingLeaves' }}
        </h1>
        <p v-if="siteDescription" class="hero-desc">{{ siteDescription }}</p>
      </template>
      <!-- 自定义标题 (文章/分类/标签等) -->
      <template v-else-if="title">
        <h1 class="hero-article-title">{{ title }}</h1>
        <p v-if="meta" class="hero-article-meta">{{ meta }}</p>
      </template>
      <!-- 其他页面: 显示路由 meta 标题 -->
      <template v-else>
        <h1 class="hero-page-title">{{ $route.meta.title || '' }}</h1>
      </template>
    </div>
  </div>
</template>

<style scoped>
.hero-banner {
  position: relative;
  width: 100%;
  min-height: 240px;
  padding: 64px 0 24px;
  background-color: var(--blog-card);
  background-size: cover;
  background-position: center;
  background-repeat: no-repeat;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
}
.hero-overlay {
  position: absolute;
  inset: 0;
  background: rgba(0, 0, 0, 0.52);
  z-index: 1;
}
html.dark .hero-overlay {
  background: linear-gradient(180deg, rgb(0 0 0 / 68%), rgb(0 0 0 / 62%) 64%, rgb(0 0 0 / 70%));
}
html.dark .has-image .hero-desc,
html.dark .has-image .hero-article-meta {
  opacity: 1;
}
.article-hero {
  min-height: 144px;
}
.article-hero.has-image {
  min-height: 200px;
}
.has-image .hero-content {
  color: var(--blog-on-image);
  text-shadow: 0 2px 8px rgba(0, 0, 0, 0.4);
}
.hero-content {
  position: relative;
  z-index: 3;
  text-align: center;
  color: var(--blog-text);
  padding: 0 24px;
  max-width: 600px;
}
.hero-title {
  font-family: var(--blog-serif);
  font-size: 34px;
  font-weight: 800;
  margin: 0;
  letter-spacing: 1px;
}
.hero-desc {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  overflow: hidden;
  font-size: 16px;
  margin: 8px 0 0;
  opacity: 0.9;
  line-height: 1.6;
}
.hero-article-title {
  font-family: var(--blog-serif);
  font-size: 30px;
  font-weight: 800;
  margin: 0;
  line-height: 1.35;
}
.hero-article-meta {
  font-size: 14px;
  margin: 8px 0 0;
  font-variant-numeric: tabular-nums;
  opacity: 0.85;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-wrap: wrap;
  gap: 4px 5px;
}
.hero-article-meta :deep(.meta-item) {
  display: inline-flex;
  align-items: center;
  gap: 3px;
}
.hero-article-meta :deep(.meta-dot) {
  opacity: 0.5;
  margin: 0 1px;
}
.hero-article-meta :deep(.iconfont) {
  font-size: 13px;
}
.hero-page-title {
  font-family: var(--blog-serif);
  font-size: 32px;
  font-weight: 800;
  margin: 0;
}

@media (max-width: 768px) {
  .hero-banner {
    min-height: 180px;
    padding-bottom: 16px;
  }
  .hero-title {
    font-size: 24px;
  }
  .hero-desc {
    font-size: 14px;
  }
  .hero-article-title {
    font-size: 22px;
  }
  .hero-page-title {
    font-size: 24px;
  }
  .article-hero:not(.has-image) {
    min-height: 128px;
  }
}
</style>
