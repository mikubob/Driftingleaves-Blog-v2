import { validateOnlineTicket } from '../utils/online.mjs'
import { assertResponse, matchesFields, request } from '../utils/request.js'

/**
 * 上报一次主页浏览记录，避免自动重试导致重复计数。
 * @param {ReturnType<typeof import('../utils/tracking.js').createPageView>} payload 浏览记录
 * @param {AbortSignal} [signal] 取消请求的信号
 * @returns {Promise<{recorded: true}>} 服务端的记录确认
 */
export async function recordPageView(payload, signal) {
  const data = await request('/home/analytics/page-views', {
    method: 'POST',
    signal,
    data: payload
  })
  assertResponse(matchesFields(data, { recorded: (value) => value === true }))
  return data
}

/**
 * 申请并校验匿名在线统计票据。
 * @param {{fingerprint: string, siteCode: string, pagePath: string, browserId?: string}} body 访客与页面信息
 * @param {AbortSignal} [signal] 取消请求的信号
 * @returns {Promise<{ticket: string, expiresIn: 30}>} 一次性票据及有效秒数
 */
export async function getOnlineTicket(body, signal) {
  return validateOnlineTicket(
    await request('/home/analytics/online/tickets', {
      signal,
      method: 'POST',
      data: body
    })
  )
}
