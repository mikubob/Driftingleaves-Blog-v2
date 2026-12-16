import { getPage, request } from '../utils/request.js'

/**
 * 分页获取友链。
 * @param {object} params 分页或筛选条件
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 分页数据，记录总数和总页数为字符串
 */
export function getLinkPage(params, signal) {
  return getPage('/blog/links', params, signal)
}

/**
 * 获取当前账号的友链申请。
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function getLinkApplication(signal) {
  return request('/blog/me/link-application', { signal })
}

/**
 * 提交友链申请。
 * @param {object} body 请求正文
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function submitLinkApplication(body) {
  return request('/blog/me/link-application', { method: 'POST', body })
}

/**
 * 删除友链申请。
 * @param {string} linkId 友链申请ID
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function deleteLinkApplication(linkId) {
  return request(`/blog/me/link-application/${linkId}`, { method: 'DELETE' })
}
