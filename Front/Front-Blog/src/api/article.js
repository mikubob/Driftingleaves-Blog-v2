import { getPage, queryString, request } from '../utils/request.js'

/** 分页获取文章。 */
export function getArticlePage(params, signal) {
  return getPage('/blog/articles', params, signal)
}

/** 按别名获取文章详情。 */
export function getArticle(slug, signal) {
  return request(`/blog/articles/${encodeURIComponent(slug)}`, { signal })
}

/** 分页获取月度归档。 */
export function getArchivePage(params, signal) {
  return getPage('/blog/archives', params, signal)
}

/** 获取文章排行榜。 */
export function getArticleRankings(params, signal) {
  return request('/blog/article-rankings' + queryString(params), { signal })
}

/** 获取文章点赞状态。 */
export function getArticleLike(articleId, signal) {
  return request(`/blog/articles/${articleId}/like`, { signal })
}

/** 点赞或取消点赞。 */
export function setArticleLike(articleId, liked) {
  return request(`/blog/articles/${articleId}/like`, { method: liked ? 'PUT' : 'DELETE' })
}
