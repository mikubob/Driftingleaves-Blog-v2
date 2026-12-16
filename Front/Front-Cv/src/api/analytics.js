import { validateOnlineTicket } from '../shared/online.mjs'
import { assertResponse, matchesFields, request } from '../utils/request.js'

/** 上报简历页面浏览记录，统计失败不影响简历展示。 */
export async function recordPageView(payload, signal) {
  const data = await request('/cv/analytics/page-views', signal, {
    method: 'POST',
    data: payload,
  })
  assertResponse(matchesFields(data, { recorded: (value) => typeof value === 'boolean' }))
  return data
}

/** 获取匿名在线统计票据。 */
export async function getOnlineTicket(body, signal) {
  return validateOnlineTicket(await request('/cv/analytics/online/tickets', signal, {
    method: 'POST',
    data: body,
  }))
}
