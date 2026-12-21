import { request } from '../utils/request.js'

/**
 * 获取当前邮件订阅。
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 业务数据
 */
export function getSubscription(signal) {
  return request('/blog/me/rss-subscription', { signal })
}

/**
 * 提交订阅邮箱。
 * @param {string} email 目标邮箱
 * @returns {Promise<object>} 业务数据
 */
export async function subscribe(email) {
  const result = await request('/blog/me/rss-subscription', { method: 'PUT', body: { email } })
  if (!result.data || typeof result.data !== 'object') {
    throw new Error('订阅数据加载异常，请稍后重试。')
  }
  return result
}

/**
 * 取消当前账号的订阅。
 * @returns {Promise<object>} 业务数据
 */
export function cancelSubscription() {
  return request('/blog/me/rss-subscription', { method: 'DELETE' })
}

/**
 * 通过邮件票据公开确认订阅，无需登录。
 * @param {string} ticket 一次性票据
 * @returns {Promise<object>} 业务数据
 */
export async function confirmSubscription(ticket) {
  const result = await request('/blog/rss-subscriptions/confirm', { method: 'POST', body: { ticket } })
  if (!result.data || typeof result.data !== 'object') {
    throw new Error('订阅确认数据加载异常，请稍后重试。')
  }
  return result
}

/**
 * 通过邮件退订。
 * @param {string} ticket 一次性票据
 * @returns {Promise<object>} 业务数据
 */
export function unsubscribeByTicket(ticket) {
  return request('/blog/rss-subscriptions/unsubscribe', { method: 'POST', body: { ticket } })
}
