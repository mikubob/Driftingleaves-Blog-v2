import { request } from '../utils/request.js'

export const resource = '/admin/rss-subscriptions'

/** 查询订阅详情。 */
export function getDetail(id, signal) {
  return request(`${resource}/${id}`, { signal })
}

/** 批量删除订阅。 */
export function deleteBatch(body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}

/** 批量修改订阅状态。 */
export function updateStatus(body) {
  return request(`${resource}/batch-status`, { method: 'PUT', body })
}
