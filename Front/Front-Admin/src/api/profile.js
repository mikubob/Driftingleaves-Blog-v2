import { request } from '../utils/request.js'

/**
 * 查询站长资料。
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 响应数据
 */
export function getProfile(signal) {
  return request('/admin/home/profile', { signal })
}

/**
 * 保存站长资料。
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据
 */
export function saveProfile(body) {
  return request('/admin/home/profile', { method: 'PUT', body })
}
