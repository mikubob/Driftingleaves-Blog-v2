/**
 * 简历端统计接口模块 - 负责浏览量上报与匿名在线统计票据申请
 * 提供简历页面访问记录提交及 WebSocket 在线握手前的一次性票据校验与获取。
 */
import { createPageView, createVisit } from '../utils/tracking.js'
import { validateOnlineTicket } from '../utils/online.js'
import { assertResponse, request } from '../utils/request.js'

/**
 * 上报简历浏览记录并校验记录结果
 *
 * 按协议组装访客标识、站内路径、页面标题与来源地址，仅当服务端明确返回
 * recorded 为 true 时视为上报成功。
 *
 * @param {Parameters<typeof createPageView>[0]} payload 访客、页面和来源信息
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<void>} 仅在确认记录成功后完成
 */
export async function recordPageView(payload, signal) {
  // 1. 组装浏览统计载荷并向简历端统计接口发起 POST 上报
  const data = await request('/cv/analytics/page-views', signal, {
    method: 'POST',
    data: createPageView(payload)
  })
  // 2. 校验服务端是否明确确认本次浏览已写入
  assertResponse(data?.recorded === true)
}

/**
 * 申请并校验匿名在线统计票据
 *
 * 先校验可选的跨站浏览器标识格式，再向服务端申请一次性票据并验证其格式与有效期。
 *
 * @param {{fingerprint: string, pagePath: string, browserId?: string}} body 访客与页面信息
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<string>} 经校验的一次性票据
 */
export async function getOnlineTicket(body, signal) {
  // 1. 若携带了跨站浏览器标识，必须为 32 位小写十六进制字符串
  if (
    body.browserId !== undefined &&
    (typeof body.browserId !== 'string' || !/^[a-f0-9]{32}$/.test(body.browserId))
  ) {
    throw Object.assign(new Error('在线统计标识无效。'), { code: 'VALIDATION_ERROR' })
  }
  // 2. 发起取票请求并对返回的一次性票据和有效期进行严格校验
  return validateOnlineTicket(
    await request('/cv/analytics/online/tickets', signal, {
      method: 'POST',
      data: { ...createVisit(body), browserId: body.browserId }
    })
  )
}
