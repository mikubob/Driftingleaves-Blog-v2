import { request } from '../utils/request.js'

export const resource = '/admin/visitors'

/**
 * 查询访客详情。
 * @param {string} id 记录ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function getDetail(id, signal) {
  return request(`${resource}/${id}`, { signal })
}

/**
 * 批量删除访客。
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function deleteBatch(body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}

/**
 * 封禁访客。
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function block(body) {
  return request(`${resource}/batch-block`, { method: 'PUT', body })
}

/**
 * 解除访客封禁。
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function unblock(body) {
  return request(`${resource}/batch-unblock`, { method: 'PUT', body })
}
