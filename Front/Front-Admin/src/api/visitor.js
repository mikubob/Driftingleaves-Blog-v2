import { request } from '../utils/request.js'
import { deleteResourceBatch, getResourceDetail } from './resource.js'

export const resource = '/admin/visitors'

/** 查询访客详情。 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/** 批量删除访客。 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}

/** 封禁访客。 */
export function block(body) {
  return request(`${resource}/batch-block`, { method: 'PUT', body })
}

/** 解除访客封禁。 */
export function unblock(body) {
  return request(`${resource}/batch-unblock`, { method: 'PUT', body })
}
