import { request } from '../utils/request.js'

export const resource = '/admin/music'

/** 查询音乐详情。 */
export function getDetail(id, signal) {
  return request(`${resource}/${id}`, { signal })
}

/** 新增或更新音乐，仅更新时携带编辑版本。 */
export function save(id, body, revision) {
  if (id) {
    return request(`${resource}/${id}`, { method: 'PUT', body, revision })
  }
  return request(resource, { method: 'POST', body })
}

/** 批量删除音乐。 */
export function deleteBatch(body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}
