import {
  deleteResourceBatch,
  getResourceDetail,
  getResourceOptions,
  saveResource,
  updateResourceStatus,
} from './resource.js'

export const resource = '/admin/categories'

/** 查询分类详情。 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/** 查询全部分类选项。 */
export function getOptionsList(signal) {
  return getResourceOptions(resource, {}, signal)
}

/** 新增或更新分类。 */
export function save(id, body) {
  return saveResource(resource, id, body)
}

/** 批量删除分类。 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}

/** 批量修改分类状态。 */
export function updateStatus(body) {
  return updateResourceStatus(resource, body)
}
