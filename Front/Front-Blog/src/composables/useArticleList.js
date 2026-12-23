/**
 * 文章列表组合式模块 - 统一处理首页、分类、标签、归档与作者页的文章分页检索逻辑
 * 自动监听路由变化并取消旧请求，校验搜索关键词长度，同时在翻页时保留既有查询参数。
 */
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { pageNumber } from '@/utils/request.js'
import { getArticlePage } from '@/api/article.js'
import { articleView } from '@/utils/format.js'
import { useResource } from '@/composables/useResource.js'

/**
 * 封装博客文章分页列表的查询与翻页交互
 * 由调用页面通过 loadFilters 补充各自的筛选维度（如分类、标签、归档月份或作者）。
 *
 * @param {number} pageSize 每页展示的文章条数
 * @param {Function} loadFilters 读取当前页面额外筛选条件的异步函数
 * @returns {object} 包含搜索词、列表资源状态、文章视图列表与翻页方法
 */
export function useArticleList(pageSize, loadFilters) {
  const route = useRoute()
  const router = useRouter()
  const searchKeyword = computed(() => typeof route.query.search === 'string' ? route.query.search.trim() : '')
  const listing = useResource(() => route.fullPath.split('#')[0], async (signal) => {
    // 1. 解析基础分页参数，并按字符数校验搜索关键词上限（防止超长输入）
    const params = { page: pageNumber(route.query.page), pageSize }
    if (searchKeyword.value) {
      if ([...searchKeyword.value].length > 100) {
        throw new Error('搜索关键词最多 100 个字符')
      }
      params.keyword = searchKeyword.value
    }
    // 2. 加载所属页面的上下文筛选条件，再合并请求文章分页接口
    const filters = await loadFilters(signal)
    return getArticlePage({ ...params, ...filters }, signal)
  })
  const articles = computed(() => listing.data?.records.map(articleView) || [])

  /**
   * 切换文章列表页码并平滑回到页面顶部
   * 保留当前路由中的搜索词等其他查询参数。
   *
   * @param {number|string} page 目标页码
   * @returns {void}
   */
  function changePage(page) {
    router.push({ query: { ...route.query, page: String(page) } })
    window.scrollTo({ top: 0, behavior: 'smooth' })
  }

  return { searchKeyword, listing, articles, changePage }
}
