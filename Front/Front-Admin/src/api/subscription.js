import { request } from '../utils/request.js'

export const resource = '/admin/rss-subscriptions'

/**
 * 查询订阅详情。
 * @param {string} id 记录ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function getDetail(id, signal) {
  return request(`${resource}/${id}`, { signal })
}

/**
 * 批量删除订阅。
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function deleteBatch(body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}

/**
 * 批量修改订阅状态。
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function updateStatus(body) {
  return request(`${resource}/batch-status`, { method: 'PUT', body })
}
