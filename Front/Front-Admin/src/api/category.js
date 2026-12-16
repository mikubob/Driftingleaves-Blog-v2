import { getOptions, request } from '../utils/request.js'

export const resource = '/admin/categories'

/** 查询分类详情。 */
export function getDetail(id, signal) {
  return request(`${resource}/${id}`, { signal })
}

/** 查询全部分类选项。 */
export function getOptionsList(signal) {
  return getOptions(resource, {}, signal)
}

/** 新增或更新分类，仅更新时携带编辑版本。 */
export function save(id, body, revision) {
  if (id) {
    return request(`${resource}/${id}`, { method: 'PUT', body, revision })
  }
  return request(resource, { method: 'POST', body })
}

/** 批量删除分类。 */
export function deleteBatch(body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}

/** 批量修改分类状态。 */
export function updateStatus(body) {
  return request(`${resource}/batch-status`, { method: 'PUT', body })
}
