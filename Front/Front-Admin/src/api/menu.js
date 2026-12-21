import { request } from '../utils/request.js'
import { deleteResourceBatch, getResourceDetail, saveResource } from './resource.js'

export const resource = '/admin/menus'

/** 查询菜单详情。 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/** 新增或更新菜单。 */
export function save(id, body) {
  return saveResource(resource, id, body)
}

/** 批量删除菜单。 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}

/** 查询菜单树。 */
export function getMenus(signal) {
  return request(resource, { signal })
}
