import { request } from '../utils/request.js'
import { validateOnlineTicket } from '../utils/online.mjs'

/**
 * 上报页面浏览记录。
 * @param {object} body 请求正文
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function recordPageView(body) {
  return request('/blog/analytics/page-views', { method: 'POST', body })
}

/**
 * 通过博客 HTTP 接口领取在线票据。
 * @param {object} body 请求正文
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 已校验的在线票据及有效期
 */
export async function getOnlineTicket(body, signal) {
  const { data } = await request('/blog/analytics/online/tickets', { method: 'POST', body, signal })
  return validateOnlineTicket(data)
}
