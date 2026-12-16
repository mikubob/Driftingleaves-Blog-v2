import { getPage, request } from '../utils/request.js'

/**
 * 分页获取文章评论或回复。
 * @param {string} articleId 文章ID
 * @param {object} params 分页或筛选条件
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 分页数据，记录总数和总页数为字符串
 */
export function getCommentPage(articleId, params, signal) {
  return getPage(`/blog/articles/${articleId}/comments`, params, signal)
}

/**
 * 分页获取留言或回复。
 * @param {object} params 分页或筛选条件
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 分页数据，记录总数和总页数为字符串
 */
export function getMessagePage(params, signal) {
  return getPage('/blog/messages', params, signal)
}

/**
 * 发表评论或回复。
 * @param {string} articleId 文章ID
 * @param {object} body 请求正文
 * @param {object} captcha 验证码标识与答案
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function postComment(articleId, body, captcha) {
  return request(`/blog/articles/${articleId}/comments`, { method: 'POST', body, captcha })
}

/**
 * 发表留言或回复。
 * @param {object} body 请求正文
 * @param {object} captcha 验证码标识与答案
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function postMessage(body, captcha) {
  return request('/blog/messages', { method: 'POST', body, captcha })
}

/**
 * 删除自己的评论或留言。
 * @param {string} kind 评论或留言类型
 * @param {string} id 记录ID
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function deleteDiscussion(kind, id) {
  return request(`/blog/me/${kind}/${id}`, { method: 'DELETE' })
}
