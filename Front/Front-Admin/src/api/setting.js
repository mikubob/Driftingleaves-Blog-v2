import { request } from '../utils/request.js'

/** 查询站点配置。 */
export function getSetting(key) {
  return request(`/admin/configs/${key}`)
}

/** 保存站点配置。 */
export function saveSetting(key, body, revision) {
  return request(`/admin/configs/${key}`, { method: 'PUT', body, revision })
}
