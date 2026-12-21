import { request } from '../utils/request.js'
import {
  deleteResourceBatch,
  getResourceDetail,
  getResourceOptions,
  saveResource,
} from './resource.js'

export const resource = '/admin/users'

/** 查询用户详情。 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/** 查询全部启用的用户选项。 */
export function getOptionsList(signal) {
  return getResourceOptions(resource, { status: 1 }, signal)
}

/** 新增或更新用户。 */
export function save(id, body) {
  return saveResource(resource, id, body)
}

/** 批量删除用户。 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}

/** 更新用户角色。 */
export function updateRoles(id, body) {
  return request(`${resource}/${id}/roles`, { method: 'PUT', body })
}
