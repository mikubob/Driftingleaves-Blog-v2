import { request } from '../utils/request.js'
import { deleteResourceBatch, getResourceDetail, reviewResourceBatch } from './resource.js'

export const resource = '/admin/messages'

/** 查询留言详情。 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/** 批量删除留言。 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}

/** 批量审核留言。 */
export function review(body) {
  return reviewResourceBatch(resource, body)
}

/** 回复留言。 */
export function reply(id, body) {
  return request(`${resource}/${id}/replies`, { method: 'POST', body })
}
