import { request } from '../utils/request.js'
import { validateOnlineTicket } from '../shared/online.mjs'

/** 上报页面浏览记录。 */
export function recordPageView(body) {
  return request('/blog/analytics/page-views', { method: 'POST', body })
}

/** 通过博客 HTTP 接口领取在线票据。 */
export async function getOnlineTicket(body, signal) {
  const { data } = await request('/blog/analytics/online/tickets', { method: 'POST', body, signal })
  return validateOnlineTicket(data)
}
