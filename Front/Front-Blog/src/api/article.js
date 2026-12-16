import { getPage, queryString, request } from '../utils/request.js'

/**
 * 分页获取文章。
 * @param {object} params 分页或筛选条件
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 分页数据，记录总数和总页数为字符串
 */
export function getArticlePage(params, signal) {
  return getPage('/blog/articles', params, signal)
}

/**
 * 按别名获取文章详情。
 * @param {string} slug 路径别名
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function getArticle(slug, signal) {
  return request(`/blog/articles/${encodeURIComponent(slug)}`, { signal })
}

/**
 * 分页获取月度归档。
 * @param {object} params 分页或筛选条件
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 分页数据，记录总数和总页数为字符串
 */
export function getArchivePage(params, signal) {
  return getPage('/blog/archives', params, signal)
}

/**
 * 获取文章排行榜。
 * @param {object} params 分页或筛选条件
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function getArticleRankings(params, signal) {
  return request('/blog/article-rankings' + queryString(params), { signal })
}

/**
 * 获取文章点赞状态。
 * @param {string} articleId 文章ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function getArticleLike(articleId, signal) {
  return request(`/blog/articles/${articleId}/like`, { signal })
}

/**
 * 点赞或取消点赞。
 * @param {string} articleId 文章ID
 * @param {boolean} liked 目标点赞状态
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function setArticleLike(articleId, liked) {
  return request(`/blog/articles/${articleId}/like`, { method: liked ? 'PUT' : 'DELETE' })
}
