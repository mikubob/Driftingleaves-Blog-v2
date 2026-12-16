import { request } from '../utils/request.js'

/**
 * 查询站点配置。
 * @param {string} key 配置键
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function getSetting(key) {
  return request(`/admin/configs/${key}`)
}

/**
 * 保存站点配置。
 * @param {string} key 配置键
 * @param {Object} body 提交字段
 * @param {string} revision 详情返回的带引号版本
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function saveSetting(key, body, revision) {
  return request(`/admin/configs/${key}`, { method: 'PUT', body, revision })
}
