import { request } from '../utils/request.js'
import { deleteResourceBatch, getResourceDetail } from './resource.js'

export const resource = '/admin/operation-logs'

/** 查询操作日志详情。 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/** 批量删除操作日志。 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}

/** 查询操作日志类型。 */
export function getTypes(signal) {
  return request(`${resource}/types`, { signal })
}
