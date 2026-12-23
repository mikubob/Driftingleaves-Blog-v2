/**
 * 统计分析接口模块 - 提供博客前台页面浏览上报与在线人数票据领取的 API 封装
 * 协作于访问埋点与 WebSocket 在线统计模块，统一通过博客 HTTP 接口完成数据上报与建连取票。
 */
import { request } from '../utils/request.js'
import { validateOnlineTicket } from '../utils/online.js'

/**
 * 上报单次页面浏览记录
 *
 * @param {object} body 浏览统计载荷（包含访客标识、路径、标题及来源等）
 * @returns {Promise<object>} 上报结果业务数据
 */
export function recordPageView(body) {
  return request('/blog/analytics/page-views', { method: 'POST', body })
}

/**
 * 通过博客 HTTP 接口领取一次性在线连接票据
 * 收到响应后立即校验票据格式与有效期，确保仅合法票据用于 WebSocket 握手。
 *
 * @param {object} body 领票请求正文（包含站点代号、访客及浏览器标识）
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 校验通过的在线票据及有效期对象
 */
export async function getOnlineTicket(body, signal) {
  // 1. 向服务端申请一次性在线票据
  const { data } = await request('/blog/analytics/online/tickets', { method: 'POST', body, signal })
  // 2. 校验票据格式与有效期后返回
  return validateOnlineTicket(data)
}
