<script setup>
import { computed } from 'vue'
import { articlePath, formatIsoDate } from '@/utils/format.js'
const props = defineProps({
  article: { type: Object, required: true }
})
const publishDate = computed(() => formatIsoDate(props.article.publishTime))
</script>

<template>
  <router-link :to="articlePath(article)" class="article-card">
    <div v-if="article.coverImage" class="card-cover">
      <img :src="article.coverImage" alt="" loading="lazy" />
    </div>
    <div class="card-body">
      <div class="card-top">
        <span v-if="article.isTop" class="card-pin">置顶</span>
        <span v-if="article.categoryName" class="card-category">{{ article.categoryName }}</span>
        <time v-if="publishDate" :datetime="publishDate">{{ publishDate }}</time>
      </div>
      <h3 class="card-title">{{ article.title }}</h3>
      <p v-if="article.summary" class="card-summary">{{ article.summary }}</p>
      <div class="card-tags" v-if="article.tagNames?.length">
        <span v-for="t in article.tagNames" :key="t" class="card-tag"
          ># {{ t }}</span
        >
      </div>
      <div class="card-meta">
        <span v-if="article.readingTime">
          <i class="iconfont icon-time" aria-hidden="true" /> {{ article.readingTime }} 分钟
        </span>
        <span :title="'浏览 ' + (article.viewCount ?? 0)">
          <i class="iconfont icon-eye" aria-hidden="true" />
          <span class="sr-only">浏览</span>{{ article.viewCount ?? 0 }}
        </span>
        <span :title="'评论 ' + (article.commentCount ?? 0)">
          <i class="iconfont icon-pinglun" aria-hidden="true" />
          <span class="sr-only">评论</span>{{ article.commentCount ?? 0 }}
        </span>
        <span class="card-like" :title="'点赞 ' + (article.likeCount ?? 0)">
          <span class="sr-only">点赞</span>
          <svg
            viewBox="0 0 24 24"
            class="card-like-icon"
            aria-hidden="true"
            xmlns="http://www.w3.org/2000/svg"
          >
            <path
              d="M17.5,1.917a6.4,6.4,0,0,0-5.5,3.3,6.4,6.4,0,0,0-5.5-3.3A6.8,6.8,0,0,0,0,8.967c0,4.547,4.786,9.513,8.8,12.88a4.974,4.974,0,0,0,6.4,0C19.214,18.48,24,13.514,24,8.967A6.8,6.8,0,0,0,17.5,1.917Zm-3.585,18.4a2.973,2.973,0,0,1-3.83,0C4.947,16.006,2,11.87,2,8.967a4.8,4.8,0,0,1,4.5-5.05A4.8,4.8,0,0,1,11,8.967a1,1,0,0,0,2,0,4.8,4.8,0,0,1,4.5-5.05A4.8,4.8,0,0,1,22,8.967C22,11.87,19.053,16.006,13.915,20.313Z"
            ></path>
          </svg>
          {{ article.likeCount ?? 0 }}
        </span>
      </div>
    </div>
  </router-link>
</template>

<style scoped>
.article-card {
  display: flex;
  gap: 0;
  background: var(--blog-card);
  border-radius: 16px;
  overflow: hidden;
  border: 1px solid var(--blog-border);
  text-decoration: none;
  color: inherit;
  transition:
    box-shadow 0.2s,
    border-color 0.2s,
    background-color 0.15s,
    transform 0.16s cubic-bezier(0.22, 1, 0.36, 1);
  animation: article-reveal 0.45s cubic-bezier(0.22, 0.8, 0.3, 1) both;
  margin-bottom: 16px;
}
/* 仅桌面悬停设备上浮，避免移动端点击后悬停态粘滞。 */
@media (hover: hover) {
  .article-card:hover {
    box-shadow: 0 4px 20px rgba(0, 0, 0, 0.06);
    transform: translateY(-2px);
  }
}
.article-card:active {
  background: var(--blog-hover);
  border-color: var(--blog-border);
  transform: scale(0.988);
}

@keyframes article-reveal {
  from {
    opacity: 0;
  }
  to {
    opacity: 1;
  }
}
.card-cover {
  flex-shrink: 0;
  width: 230px;
  min-height: 170px;
  overflow: hidden;
}
.card-cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
  transition: transform 0.3s;
}
@media (hover: hover) {
  .article-card:hover .card-cover img {
    transform: scale(1.05);
  }
}

.card-body {
  flex: 1;
  min-width: 0;
  padding: 16px 24px;
  display: flex;
  flex-direction: column;
  justify-content: center;
  position: relative;
}
.card-top {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
  flex-wrap: wrap;
  font-variant-numeric: tabular-nums;
  font-size: 12px;
  color: var(--blog-text3);
}

.card-category {
  color: var(--blog-text2);
  font-weight: 500;
}
.card-pin {
  padding: 0 8px;
  border-radius: 8px;
  background: var(--blog-hover);
  color: var(--blog-text2);
  font-size: 12px;
  font-weight: 600;
}
.card-title {
  font-family: var(--blog-serif);
  font-size: 18px;
  font-weight: 700;
  margin: 0 0 8px;
  line-height: 1.4;
  color: var(--blog-text);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.card-summary {
  font-size: 14px;
  color: var(--blog-text2);
  margin: 0 0 8px;
  line-height: 1.65;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.card-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  margin-bottom: 8px;
}
.card-tag {
  font-size: 11px;
  color: var(--blog-text3);
  padding: 0 8px;
  background: var(--blog-hover);
  border-radius: 8px;
}
.card-meta {
  display: flex;
  gap: 4px 12px;
  flex-wrap: wrap;
  font-variant-numeric: tabular-nums;
  font-size: 12px;
  color: var(--blog-text3);
  margin-top: auto;
}
.card-meta .iconfont {
  font-size: 12px;
  margin-right: 4px;
}
.card-like {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip-path: inset(50%);
}
.card-like-icon {
  width: 12px;
  height: 12px;
  fill: none;
  stroke: currentColor;
  stroke-width: 0.85px;
  flex-shrink: 0;
}

@media (max-width: 600px) {
  .article-card {
    flex-direction: column;
  }
  .card-body {
    padding: 16px;
  }
  .card-cover {
    width: 100%;
    min-height: 0;
    aspect-ratio: 3;
  }
}

</style>
