import { request } from '../utils/request.js'

export const resource = '/admin/home/social-links'

/**
 * 查询社交链接详情。
 * @param {string} id 记录ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 响应数据
 */
export function getDetail(id, signal) {
  return request(`${resource}/${id}`, { signal })
}

/**
 * 新增或更新社交链接。
 * @param {string} id 记录ID，新增时可省略
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据
 */
export function save(id, body) {
  if (id) {
    return request(`${resource}/${id}`, { method: 'PUT', body })
  }
  return request(resource, { method: 'POST', body })
}

/**
 * 批量删除社交链接。
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据
 */
export function deleteBatch(body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}
