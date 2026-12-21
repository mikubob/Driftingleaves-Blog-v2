import {
  deleteResourceBatch,
  getResourceDetail,
  getResourceOptions,
  saveResource,
} from './resource.js'

export const resource = '/admin/tags'

/** 查询标签详情。 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/** 查询全部标签选项。 */
export function getOptionsList(signal) {
  return getResourceOptions(resource, {}, signal)
}

/** 新增或更新标签。 */
export function save(id, body) {
  return saveResource(resource, id, body)
}

/** 批量删除标签。 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}
