import {
  deleteResourceBatch,
  getResourceDetail,
  getResourceOptions,
  saveResource,
} from './resource.js'

export const resource = '/admin/permissions'

/** 查询权限详情。 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/** 查询全部权限选项。 */
export function getOptionsList(signal) {
  return getResourceOptions(resource, {}, signal)
}

/** 新增或更新权限。 */
export function save(id, body) {
  return saveResource(resource, id, body)
}

/** 批量删除权限。 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}
