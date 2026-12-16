import { validateOnlineTicket } from '../utils/online.mjs'
import { assertResponse, matchesFields, request } from '../utils/request.js'

/**
 * 上报简历浏览记录并校验记录结果。
 * @param {object} payload 已去除查询参数和片段的浏览记录
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<{recorded: boolean}>} 是否已记录
 */
export async function recordPageView(payload, signal) {
  const data = await request('/cv/analytics/page-views', signal, {
    method: 'POST',
    data: payload
  })
  assertResponse(matchesFields(data, { recorded: (value) => typeof value === 'boolean' }))
  return data
}

/**
 * 申请并校验匿名在线统计票据。
 * @param {object} body 站点、页面和访客信息
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<{ticket: string, expiresIn: number}>} 一次性票据及有效秒数
 */
export async function getOnlineTicket(body, signal) {
  return validateOnlineTicket(
    await request('/cv/analytics/online/tickets', signal, {
      method: 'POST',
      data: body
    })
  )
}
