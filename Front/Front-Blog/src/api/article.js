/**
 * 文章接口模块 - 提供博客前台文章、归档、排行与点赞相关的 API 请求封装
 * 涵盖文章分页检索、按别名读取正文、月度归档分页、热门排行以及文章点赞状态的查询与切换。
 */
import { getPage, queryString, request } from '../utils/request.js'

/**
 * 分页获取公开文章列表
 *
 * @param {object} params 分页或筛选条件（如分类、标签、归档月份、关键词等）
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 分页数据，记录总数和总页数均为字符串
 */
export function getArticlePage(params, signal) {
  return getPage('/blog/articles', params, signal)
}

/**
 * 按路径别名获取文章详情
 * 对别名进行 URL 编码，避免特殊字符破坏路径结构。
 *
 * @param {string} slug 文章路径别名
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 文章详情业务数据
 */
export function getArticle(slug, signal) {
  return request(`/blog/articles/${encodeURIComponent(slug)}`, { signal })
}

/**
 * 分页获取按月汇总的文章归档列表
 *
 * @param {object} params 分页或筛选条件
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 分页数据，记录总数和总页数均为字符串
 */
export function getArchivePage(params, signal) {
  return getPage('/blog/archives', params, signal)
}

/**
 * 获取热门文章排行榜
 *
 * @param {object} params 排行维度与数量等筛选条件
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 排行榜业务数据
 */
export function getArticleRankings(params, signal) {
  return request('/blog/article-rankings' + queryString(params), { signal })
}

/**
 * 查询当前用户对指定文章的点赞状态
 *
 * @param {string} articleId 文章字符串 ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 点赞状态业务数据
 */
export function getArticleLike(articleId, signal) {
  return request(`/blog/articles/${articleId}/like`, { signal })
}

/**
 * 点赞或取消点赞指定文章
 * 根据目标状态选择 PUT（点赞）或 DELETE（取消点赞）方法。
 *
 * @param {string} articleId 文章字符串 ID
 * @param {boolean} liked 目标点赞状态，true 表示点赞，false 表示取消点赞
 * @returns {Promise<object>} 操作结果业务数据
 */
export function setArticleLike(articleId, liked) {
  return request(`/blog/articles/${articleId}/like`, { method: liked ? 'PUT' : 'DELETE' })
}
