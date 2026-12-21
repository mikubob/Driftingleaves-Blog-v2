import { request } from '../utils/request.js'
import {
  deleteResourceBatch,
  getResourceDetail,
  getResourceOptions,
  saveResource,
} from './resource.js'

export const resource = '/admin/roles'

/** 查询角色详情。 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/** 查询全部角色选项。 */
export function getOptionsList(signal) {
  return getResourceOptions(resource, {}, signal)
}

/** 新增或更新角色。 */
export function save(id, body) {
  return saveResource(resource, id, body)
}

/** 批量删除角色。 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}

/** 更新角色权限和菜单。 */
export function updateGrants(id, body) {
  return request(`${resource}/${id}/grants`, { method: 'PUT', body })
}
