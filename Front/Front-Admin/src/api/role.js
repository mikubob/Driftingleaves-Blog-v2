import { getOptions, request } from '../utils/request.js'

export const resource = '/admin/roles'

/** 查询角色详情。 */
export function getDetail(id, signal) {
  return request(`${resource}/${id}`, { signal })
}

/** 查询全部角色选项。 */
export function getOptionsList(signal) {
  return getOptions(resource, {}, signal)
}

/** 新增或更新角色，仅更新时携带编辑版本。 */
export function save(id, body, revision) {
  if (id) {
    return request(`${resource}/${id}`, { method: 'PUT', body, revision })
  }
  return request(resource, { method: 'POST', body })
}

/** 批量删除角色。 */
export function deleteBatch(body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}

/** 更新角色权限和菜单。 */
export function updateGrants(id, body, revision) {
  return request(`${resource}/${id}/grants`, { method: 'PUT', body, revision })
}
