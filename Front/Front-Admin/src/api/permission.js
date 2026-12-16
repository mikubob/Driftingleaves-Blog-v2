import { getOptions, request } from '../utils/request.js'

export const resource = '/admin/permissions'

/** 查询权限详情。 */
export function getDetail(id, signal) {
  return request(`${resource}/${id}`, { signal })
}

/** 查询全部权限选项。 */
export function getOptionsList(signal) {
  return getOptions(resource, {}, signal)
}

/** 新增或更新权限，仅更新时携带编辑版本。 */
export function save(id, body, revision) {
  if (id) {
    return request(`${resource}/${id}`, { method: 'PUT', body, revision })
  }
  return request(resource, { method: 'POST', body })
}

/** 批量删除权限。 */
export function deleteBatch(body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}
