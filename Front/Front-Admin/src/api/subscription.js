import { deleteResourceBatch, getResourceDetail, updateResourceStatus } from './resource.js'

export const resource = '/admin/subscriptions'

/** 查询订阅详情。 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/** 批量删除订阅。 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}

/** 批量修改订阅状态。 */
export function updateStatus(body) {
  return updateResourceStatus(resource, body)
}
