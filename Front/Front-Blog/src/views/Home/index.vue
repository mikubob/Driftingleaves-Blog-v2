<script setup>
/**
 * 博客首页
 * 将搜索词同步到路由，并根据屏幕宽度决定是否加载时间组件。
 */
import { defineAsyncComponent, inject, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { isId } from '@/utils/request.js'
import { getAuthor } from '@/api/taxonomy.js'
import { useArticleList } from '@/composables/useArticleList.js'
import ArticleCard from '@/components/article/ArticleCard.vue'
import SidebarCard from '@/components/layout/SidebarCard.vue'
import ListPager from '@/components/common/ListPager.vue'
const HomeTimeWidgets = defineAsyncComponent(() => import('@/components/common/HomeTimeWidgets.vue'))
const route = useRoute()
const router = useRouter()
const { articleTitle, articleMeta } = inject('setHero')
const showTimeWidgets = ref(false)
const widgetMediaQuery = window.matchMedia('(min-width: 1221px)')
const syncWidgets = (event) => {
  showTimeWidgets.value = event.matches
}
onMounted(() => {
  showTimeWidgets.value = widgetMediaQuery.matches
  widgetMediaQuery.addEventListener('change', syncWidgets)
})
onUnmounted(() => widgetMediaQuery.removeEventListener('change', syncWidgets))
const { searchKeyword, listing, articles, changePage } = useArticleList(6, async (signal) => {
  const filters = {}
  if (route.params.userId) {
    if (!isId(route.params.userId)) {
      throw new Error('作者地址无效')
    }
    const { data } = await getAuthor(route.params.userId, signal)
    // 切换作者后，旧请求返回的昵称和简介不能覆盖当前头图。
    signal.throwIfAborted()
    filters.authorId = data.userId
    articleTitle.value = data.nickname + '的文章'
    articleMeta.value = data.intro || ''
  }
  if (route.params.month) {
    if (!/^[1-9]\d{3}-(0[1-9]|1[0-2])$/.test(route.params.month)) {
      throw new Error('归档月份无效')
    }
    filters.month = route.params.month
    articleTitle.value = filters.month + ' 的文章'
    articleMeta.value = '按 UTC 月份归档'
  }

  return filters
})
const keyword = ref(searchKeyword.value)

watch(searchKeyword, (search) => {
  keyword.value = search
})

/**
 * 按输入的关键词查询文章。
 * @returns {void}
 */
function submitSearch() {
  const search = keyword.value.trim()
  keyword.value = search
  router.push({ path: '/', query: search ? { search } : {} })
}

function clearSearch() {
  keyword.value = ''
  router.push('/')
}
</script>

<template>
  <div class="home-page">
    <div class="home-content">
      <div v-if="showTimeWidgets" class="left-widget-col">
        <HomeTimeWidgets />
      </div>
      <div class="article-col">
        <header v-if="route.name === 'home'" class="article-toolbar">
          <h2>{{ searchKeyword ? '搜索结果' : '最新文章' }}</h2>
          <form class="article-search" role="search" @submit.prevent="submitSearch">
            <input
              v-model="keyword"
              type="search"
              placeholder="搜索文章…"
              aria-label="搜索文章"
              maxlength="100"
            />
            <button type="submit">
              <i aria-hidden="true" class="iconfont icon-sousuo" />
              搜索
            </button>
          </form>
        </header>
        <div v-if="searchKeyword" class="search-result-tip">
          <span>
            搜索:
            <strong>{{ searchKeyword }}</strong>
          </span>
          <span v-if="listing.data" class="search-count">{{ listing.data.total }} 篇结果</span>
          <button type="button" class="clear-search" @click="clearSearch">清除搜索</button>
        </div>
        <p v-if="listing.error" role="alert">
          {{ listing.error }}
          <button @click="listing.reload">重试</button>
        </p>
        <div v-if="listing.loading" class="loading-placeholder">
          <div v-for="i in 4" :key="i" class="skeleton-card">
            <div class="skeleton-cover" />
            <div class="skeleton-body">
              <div class="skeleton-line w60" />
              <div class="skeleton-line w90" />
              <div class="skeleton-line w40" />
            </div>
          </div>
        </div>
        <template v-else-if="articles.length">
          <ArticleCard v-for="article in articles" :key="article.id" :article="article" />
          <div v-if="listing.data && BigInt(listing.data.totalPages) > 1n" class="pagination-wrap">
            <ListPager :data="listing.data" @change="changePage" />
          </div>
        </template>
        <div v-else-if="!listing.error" class="empty-tip">暂无文章</div>
      </div>
      <SidebarCard />
    </div>
  </div>
</template>

<style scoped>
.home-page {
  width: 100%;
}

.home-content {
  display: grid;
  grid-template-columns: minmax(220px, 240px) minmax(0, 1fr) minmax(248px, 280px);
  gap: 24px;
  align-items: start;
}

.left-widget-col {
  min-width: 0;
  position: sticky;
  top: 74px;
  align-self: flex-start;
}

.article-col {
  min-width: 0;
}

.article-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
  padding: 12px 16px;
  border: 1px solid var(--blog-border);
  border-radius: 16px;
  background: var(--blog-card);
}

.article-toolbar h2 {
  flex-shrink: 0;
  margin: 0;
  font-family: var(--blog-serif);
  font-size: 17px;
}

.article-search {
  display: flex;
  flex: 0 1 296px;
  min-width: 0;
  min-height: 36px;
  border: 1px solid var(--blog-control-border);
  border-radius: 12px;
  background: var(--blog-hover);
  font-size: 14px;
  transition: border-color 0.2s;
}

.article-search:focus-within {
  border-color: var(--blog-accent);
}

.article-search input {
  flex: 1;
  min-width: 0;
  padding: 0 12px;
  border: 0;
  border-radius: 11px 0 0 11px;
  background: transparent;
  color: var(--blog-text);
  font: inherit;
  outline: none;
}

.article-search button {
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 0 12px;
  border: 0;
  border-left: 1px solid var(--blog-border);
  border-radius: 0 11px 11px 0;
  background: var(--blog-card);
  color: var(--blog-text);
  font: inherit;
  white-space: nowrap;
  cursor: pointer;
  transition: background 0.2s;
}

.article-search button:hover {
  background: var(--blog-hover);
}

.search-result-tip {
  padding: 12px 16px;
  font-size: 14px;
  color: var(--blog-text2);
  background: var(--blog-card);
  border-radius: 16px;
  border: 1px solid var(--blog-border);
  margin-bottom: 16px;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.search-result-tip > span:first-child {
  flex: 1 1 180px;
  min-width: 0;
  max-width: 100%;
  overflow-wrap: anywhere;
}

.search-count {
  font-variant-numeric: tabular-nums;
  color: var(--blog-text3);
  font-size: 13px;
}

.clear-search {
  flex-shrink: 0;
  padding: 4px 12px;
  border: 1px solid var(--blog-border);
  border-radius: 4px;
  background: var(--blog-card);
  font: inherit;
  white-space: nowrap;
  color: var(--blog-text);
  cursor: pointer;
  font-weight: 600;
  margin-left: auto;
}

.skeleton-card {
  display: flex;
  gap: 0;
  background: var(--blog-card);
  border-radius: 16px;
  overflow: hidden;
  margin-bottom: 16px;
  border: 1px solid var(--blog-border);
}

.skeleton-cover {
  width: 230px;
  min-height: 170px;
  background: var(--blog-hover);
  flex-shrink: 0;
}

.skeleton-body {
  flex: 1;
  padding: 16px 24px;
  display: flex;
  flex-direction: column;
  justify-content: center;
}

.skeleton-line {
  height: 14px;
  background: var(--blog-hover);
  border-radius: 4px;
  margin-bottom: 8px;
}

html.dark .skeleton-cover,
html.dark .skeleton-line {
  background: linear-gradient(90deg, var(--blog-skeleton-base) 25%, var(--blog-skeleton-highlight) 37%, var(--blog-skeleton-base) 63%);
  background-size: 400% 100%;
}

.w60 {
  width: 60%;
}

.w90 {
  width: 90%;
}

.w40 {
  width: 40%;
}

.pagination-wrap {
  margin-top: 24px;
  display: flex;
  justify-content: center;
}

.empty-tip {
  padding: 60px 0;
  text-align: center;
  color: var(--blog-text3);
  font-size: 14px;
  background: var(--blog-card);
  border-radius: 16px;
  border: 1px solid var(--blog-border);
}

.article-toolbar:has(+ .empty-tip) {
  margin-bottom: 0;
  border-radius: 16px 16px 0 0;
}

.article-toolbar + .empty-tip {
  border-color: var(--blog-border);
  border-top: 0;
  border-radius: 0 0 16px 16px;
}

@media (max-width: 1440px) {
  .home-content {
    grid-template-columns: minmax(208px, 224px) minmax(0, 1fr) minmax(236px, 264px);
    gap: 22px;
  }
}

@media (max-width: 1220px) {
  .home-content {
    grid-template-columns: minmax(0, 1fr) minmax(236px, 280px);
    grid-template-areas:
      'main right'
      'left right';
    align-items: start;
  }

  .article-col {
    grid-area: main;
  }

  .left-widget-col {
    grid-area: left;
    position: static;
  }

  :deep(.sidebar) {
    grid-area: right;
  }
}

@media (max-width: 960px) {
  .home-content {
    grid-template-columns: 1fr;
    grid-template-areas:
      'main'
      'left'
      'right';
  }
}

@media (max-width: 600px) {
  .article-toolbar {
    gap: 8px;
    padding: 8px 12px;
  }

  .article-search {
    min-height: 40px;
  }

  .article-search input {
    font-size: 16px;
  }

  .search-result-tip {
    font-size: 13px;
    padding: 8px 12px;
  }

  .skeleton-card {
    flex-direction: column;
  }

  .skeleton-cover {
    width: 100%;
    aspect-ratio: 3;
    min-height: 0;
  }
}
</style>
