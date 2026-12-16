import { validateOnlineTicket } from '../shared/online.mjs'
import { assertResponse, matchesFields, request } from '../utils/request.js'

/** 发送一次浏览统计，失败由调用方处理，不自动重试可能已保存的 POST 请求。 */
export async function recordPageView(payload, signal) {
  const data = await request('/home/analytics/page-views', {
    method: 'POST',
    signal,
    data: payload,
  })
  assertResponse(matchesFields(data, { recorded: (value) => value === true }))
  return data
}

/** 获取匿名在线统计票据。 */
export async function getOnlineTicket(body, signal) {
  return validateOnlineTicket(await request('/home/analytics/online/tickets', {
    signal,
    method: 'POST',
    data: body,
  }))
}
