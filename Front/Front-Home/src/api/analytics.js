import { createPageView, createVisit } from '../utils/tracking.js'
import { validateOnlineTicket } from '../utils/online.mjs'
import { assertResponse, matchesFields, request } from '../utils/request.js'

/**
 * 上报一次主页浏览记录，避免自动重试导致重复计数。
 * @param {Parameters<typeof createPageView>[0]} payload 访客、页面和来源信息
 * @param {AbortSignal} [signal] 取消请求的信号
 * @returns {Promise<void>} 仅在确认记录成功后完成
 */
export async function recordPageView(payload, signal) {
  const data = await request('/home/analytics/page-views', {
    method: 'POST',
    signal,
    data: createPageView(payload)
  })
  assertResponse(matchesFields(data, { recorded: (value) => value === true }))
}

/**
 * 申请并校验匿名在线统计票据。
 * @param {{fingerprint: string, pagePath: string, browserId?: string}} body 访客与页面信息
 * @param {AbortSignal} [signal] 取消请求的信号
 * @returns {Promise<string>} 经校验的一次性票据
 */
export async function getOnlineTicket(body, signal) {
  if (
    body.browserId !== undefined &&
    (typeof body.browserId !== 'string' || !/^[a-f0-9]{32}$/.test(body.browserId))
  ) {
    throw Object.assign(new Error('在线统计标识无效。'), { code: 'VALIDATION_ERROR' })
  }
  return validateOnlineTicket(
    await request('/home/analytics/online/tickets', {
      signal,
      method: 'POST',
      data: { ...createVisit(body), browserId: body.browserId }
    })
  )
}
