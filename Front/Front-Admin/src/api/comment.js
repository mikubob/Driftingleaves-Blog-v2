import { request } from '../utils/request.js'

export const resource = '/admin/comments'

/** 查询评论详情。 */
export function getDetail(id, signal) {
  return request(`${resource}/${id}`, { signal })
}

/** 批量删除评论。 */
export function deleteBatch(body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}

/** 批量审核评论。 */
export function review(body) {
  return request(`${resource}/batch-review`, { method: 'PUT', body })
}
