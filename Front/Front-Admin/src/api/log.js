import { request } from '../utils/request.js'

export const resource = '/admin/operation-logs'

/** 查询操作日志详情。 */
export function getDetail(id, signal) {
  return request(`${resource}/${id}`, { signal })
}

/** 批量删除操作日志。 */
export function deleteBatch(body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}

/** 查询操作日志类型。 */
export function getTypes() {
  return request(`${resource}/types`)
}
