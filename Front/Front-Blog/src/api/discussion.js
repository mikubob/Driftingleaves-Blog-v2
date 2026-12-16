import { getPage, request } from '../utils/request.js'

/** 分页获取文章评论或回复。 */
export function getCommentPage(articleId, params, signal) {
  return getPage(`/blog/articles/${articleId}/comments`, params, signal)
}

/** 分页获取留言或回复。 */
export function getMessagePage(params, signal) {
  return getPage('/blog/messages', params, signal)
}

/** 发表评论或回复。 */
export function postComment(articleId, body, captcha) {
  return request(`/blog/articles/${articleId}/comments`, { method: 'POST', body, captcha })
}

/** 发表留言或回复。 */
export function postMessage(body, captcha) {
  return request('/blog/messages', { method: 'POST', body, captcha })
}

/** 删除自己的评论或留言。 */
export function deleteDiscussion(kind, id) {
  return request(`/blog/me/${kind}/${id}`, { method: 'DELETE' })
}
