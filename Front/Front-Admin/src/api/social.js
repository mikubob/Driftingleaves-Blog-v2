import { request } from '../utils/request.js'

export const resource = '/admin/home/social-links'

/** 查询社交链接详情。 */
export function getDetail(id, signal) {
  return request(`${resource}/${id}`, { signal })
}

/** 新增或更新社交链接，仅更新时携带编辑版本。 */
export function save(id, body, revision) {
  if (id) {
    return request(`${resource}/${id}`, { method: 'PUT', body, revision })
  }
  return request(resource, { method: 'POST', body })
}

/** 批量删除社交链接。 */
export function deleteBatch(body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}
