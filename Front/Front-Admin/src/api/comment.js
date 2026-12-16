import { request } from '../utils/request.js'

export const resource = '/admin/comments'

/**
 * 查询评论详情。
 * @param {string} id 记录ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function getDetail(id, signal) {
  return request(`${resource}/${id}`, { signal })
}

/**
 * 批量删除评论。
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function deleteBatch(body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}

/**
 * 批量审核评论。
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function review(body) {
  return request(`${resource}/batch-review`, { method: 'PUT', body })
}
