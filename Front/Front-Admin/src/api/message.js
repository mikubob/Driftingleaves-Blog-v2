import { request } from '../utils/request.js'

export const resource = '/admin/messages'

/** 查询留言详情。 */
export function getDetail(id, signal) {
  return request(`${resource}/${id}`, { signal })
}

/** 批量删除留言。 */
export function deleteBatch(body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}

/** 批量审核留言。 */
export function review(body) {
  return request(`${resource}/batch-review`, { method: 'PUT', body })
}

/** 回复留言。 */
export function reply(id, body) {
  return request(`${resource}/${id}/replies`, { method: 'POST', body })
}
