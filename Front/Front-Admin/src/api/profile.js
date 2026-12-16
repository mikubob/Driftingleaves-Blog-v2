import { request } from '../utils/request.js'

/** 查询站长资料。 */
export function getProfile() {
  return request('/admin/home/profile')
}

/** 保存站长资料。 */
export function saveProfile(body, revision) {
  return request('/admin/home/profile', { method: 'PUT', body, revision })
}
