/**
 * 邮件订阅接口模块 - 提供博客前台 RSS 邮件订阅的查询、开通、确认与退订 API 封装
 * 包含需登录态的个人订阅管理，以及通过邮件一次性票据完成的公开确认和退订入口。
 */
import { request } from '../utils/request.js'

/**
 * 获取当前登录账号的邮件订阅状态
 *
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 订阅详情业务数据
 */
export function getSubscription(signal) {
  return request('/blog/me/rss-subscription', { signal })
}

/**
 * 为当前账号提交或更新邮件订阅邮箱
 * 响应体缺少有效对象数据时主动抛出提示错误，防止页面渲染空态异常。
 *
 * @param {string} email 接收订阅推送的目标邮箱
 * @returns {Promise<object>} 订阅状态业务数据
 */
export async function subscribe(email) {
  // 1. 提交订阅邮箱到服务端
  const result = await request('/blog/me/rss-subscription', { method: 'PUT', body: { email } })
  // 2. 校验返回数据结构完整性
  if (!result.data || typeof result.data !== 'object') {
    throw new Error('订阅数据加载异常，请稍后重试。')
  }
  return result
}

/**
 * 取消当前登录账号的邮件订阅
 *
 * @returns {Promise<object>} 取消结果业务数据
 */
export function cancelSubscription() {
  return request('/blog/me/rss-subscription', { method: 'DELETE' })
}

/**
 * 通过邮件内的一次性票据公开确认订阅
 * 该入口无需登录态，响应缺少有效数据时抛出明确提示。
 *
 * @param {string} ticket 邮件确认链接中的一次性票据
 * @returns {Promise<object>} 确认后的订阅状态业务数据
 */
export async function confirmSubscription(ticket) {
  // 1. 使用一次性票据向服务端提交订阅确认
  const result = await request('/blog/rss-subscriptions/confirm', { method: 'POST', body: { ticket } })
  // 2. 校验确认响应的数据对象是否有效
  if (!result.data || typeof result.data !== 'object') {
    throw new Error('订阅确认数据加载异常，请稍后重试。')
  }
  return result
}

/**
 * 通过邮件内的一次性票据公开退订
 *
 * @param {string} ticket 邮件退订链接中的一次性票据
 * @returns {Promise<object>} 退订结果业务数据
 */
export function unsubscribeByTicket(ticket) {
  return request('/blog/rss-subscriptions/unsubscribe', { method: 'POST', body: { ticket } })
}
