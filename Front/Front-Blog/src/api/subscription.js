import { request } from '../utils/request.js'

/**
 * 获取当前邮件订阅。
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function getSubscription(signal) {
  return request('/blog/me/rss-subscription', { signal })
}

/**
 * 提交订阅邮箱。
 * @param {string} email 目标邮箱
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function subscribe(email) {
  return request('/blog/me/rss-subscription', { method: 'PUT', body: { email } })
}

/**
 * 取消当前账号的订阅。
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function cancelSubscription() {
  return request('/blog/me/rss-subscription', { method: 'DELETE' })
}

/**
 * 通过邮件确认订阅。
 * @param {string} ticket 一次性票据
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function confirmSubscription(ticket) {
  return request('/blog/me/rss-subscription/confirm', { method: 'POST', body: { ticket } })
}

/**
 * 通过邮件退订。
 * @param {string} ticket 一次性票据
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function unsubscribeByTicket(ticket) {
  return request('/blog/rss-subscriptions/unsubscribe', { method: 'POST', body: { ticket } })
}
