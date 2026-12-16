import { request } from '../utils/request.js'

/** 获取当前邮件订阅。 */
export function getSubscription(signal) {
  return request('/blog/me/rss-subscription', { signal })
}

/** 提交订阅邮箱。 */
export function subscribe(email) {
  return request('/blog/me/rss-subscription', { method: 'PUT', body: { email } })
}

/** 取消当前账号的订阅。 */
export function cancelSubscription() {
  return request('/blog/me/rss-subscription', { method: 'DELETE' })
}

/** 通过邮件确认订阅。 */
export function confirmSubscription(ticket) {
  return request('/blog/me/rss-subscription/confirm', { method: 'POST', body: { ticket } })
}

/** 通过邮件退订。 */
export function unsubscribeByTicket(ticket) {
  return request('/blog/rss-subscriptions/unsubscribe', { method: 'POST', body: { ticket } })
}
