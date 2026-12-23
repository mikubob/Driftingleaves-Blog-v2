/**
 * 互动讨论接口模块 - 提供博客前台文章评论与站点留言的查询、发表和删除 API 封装
 * 支持评论及楼中楼回复分页加载、带验证码的发表提交，以及用户自助删除个人互动记录。
 */
import { getPage, request } from '../utils/request.js'

/**
 * 分页获取指定文章的评论或回复列表
 *
 * @param {string} articleId 文章字符串 ID
 * @param {object} params 分页或筛选条件（如父评论 ID、页码等）
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 分页数据，记录总数和总页数均为字符串
 */
export function getCommentPage(articleId, params, signal) {
  return getPage(`/blog/articles/${articleId}/comments`, params, signal)
}

/**
 * 分页获取站点留言板记录或回复列表
 *
 * @param {object} params 分页或筛选条件
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 分页数据，记录总数和总页数均为字符串
 */
export function getMessagePage(params, signal) {
  return getPage('/blog/messages', params, signal)
}

/**
 * 发表文章评论或回复
 *
 * @param {string} articleId 文章字符串 ID
 * @param {object} body 评论正文及回复目标等字段
 * @param {object} captcha 验证码标识与答案
 * @returns {Promise<object>} 新建评论业务数据
 */
export function postComment(articleId, body, captcha) {
  return request(`/blog/articles/${articleId}/comments`, { method: 'POST', body, captcha })
}

/**
 * 发表站点留言或回复
 *
 * @param {object} body 留言正文及回复目标等字段
 * @param {object} captcha 验证码标识与答案
 * @returns {Promise<object>} 新建留言业务数据
 */
export function postMessage(body, captcha) {
  return request('/blog/messages', { method: 'POST', body, captcha })
}

/**
 * 删除当前账号自己发表的评论或留言
 *
 * @param {string} kind 记录类型（comments 或 messages）
 * @param {string} id 评论或留言字符串 ID
 * @returns {Promise<object>} 删除结果业务数据
 */
export function deleteDiscussion(kind, id) {
  return request(`/blog/me/${kind}/${id}`, { method: 'DELETE' })
}
