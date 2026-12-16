import { request } from '../utils/request.js'

export const resource = '/admin/page-views'

/**
 * 批量删除浏览记录。
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function deleteBatch(body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}
