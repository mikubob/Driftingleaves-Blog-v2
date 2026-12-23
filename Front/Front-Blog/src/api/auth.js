/**
 * 认证授权接口模块 - 提供博客前台登录、注册、验证码及第三方 OAuth 授权绑定的 API 封装
 * 涵盖图形与算术验证码拉取、账密/邮箱登录注册、退出登录以及第三方平台授权、换票与解绑。
 */
import { request } from '../utils/request.js'

/**
 * 获取图形验证码或算术验证码
 * 图形验证码触发限流时交由表单局部提示，算术验证码沿用常规异常处理。
 *
 * @param {boolean} arithmetic 是否获取算术验证码，false 时获取图形验证码
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 验证码标识与图片或题目业务数据
 */
export function getCaptcha(arithmetic, signal) {
  return request(arithmetic ? '/blog/auth/math-captcha' : '/blog/auth/captcha', {
    signal, rateLimitInForm: !arithmetic,
  })
}

/**
 * 注册博客账号
 *
 * @param {object} body 注册表单请求正文
 * @param {object} captcha 验证码标识与答案
 * @returns {Promise<object>} 注册结果与会话业务数据
 */
export function registerAccount(body, captcha) {
  return request('/blog/auth/register', { method: 'POST', body, captcha })
}

/**
 * 使用账号密码登录
 *
 * @param {object} body 登录凭据请求正文
 * @param {object} captcha 验证码标识与答案
 * @returns {Promise<object>} 登录结果与会话业务数据
 */
export function loginWithPassword(body, captcha) {
  return request('/blog/auth/login', { method: 'POST', body, captcha })
}

/**
 * 使用邮箱验证码登录
 *
 * @param {object} body 邮箱与验证码请求正文
 * @param {object} captcha 图形验证码标识与答案
 * @returns {Promise<object>} 登录结果与会话业务数据
 */
export function loginWithEmail(body, captcha) {
  return request('/blog/auth/email-login', { method: 'POST', body, captcha })
}

/**
 * 发送注册或登录场景的邮箱验证码
 * 限流响应交由当前表单局部提示，不跳转全局错误页。
 *
 * @param {object} body 目标邮箱及用途等请求正文
 * @param {object} captcha 图形验证码标识与答案
 * @returns {Promise<object>} 发送结果业务数据
 */
export function requestEmailCode(body, captcha) {
  return request('/blog/auth/email-code', { method: 'POST', body, captcha, rateLimitInForm: true })
}

/**
 * 退出当前登录会话
 *
 * @returns {Promise<object>} 退出结果业务数据
 */
export function logoutAccount() {
  return request('/blog/auth/logout', { method: 'POST' })
}

/**
 * 获取站点已启用的第三方登录平台列表
 *
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 可用第三方平台列表业务数据
 */
export function getOAuthProviders(signal) {
  return request('/blog/auth/oauth/providers', { signal })
}

/**
 * 申请第三方登录或账号绑定的授权跳转地址
 *
 * @param {string} source 第三方平台标识
 * @param {string} operation 授权操作类型（LOGIN 登录或 BIND 绑定）
 * @param {AbortSignal} [signal] 关闭授权弹窗时触发的取消信号
 * @returns {Promise<object>} 包含授权跳转地址的业务数据
 */
export function authorizeOAuth(source, operation, signal) {
  return request(`/blog/auth/oauth/${encodeURIComponent(source)}/authorize`, {
    method: 'POST', body: { operation }, signal,
  })
}

/**
 * 使用一次性回调票据兑换第三方登录或绑定结果
 *
 * @param {string} ticket 授权回调页传回的一次性票据
 * @param {AbortSignal} [signal] 结束授权流程时的取消信号
 * @returns {Promise<object>} 登录会话或绑定结果业务数据
 */
export function exchangeOAuthTicket(ticket, signal) {
  return request('/blog/auth/oauth/exchange', { method: 'POST', body: { ticket }, signal })
}

/**
 * 获取当前账号已绑定的第三方平台列表
 *
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 绑定记录列表业务数据
 */
export function getOAuthBindings(signal) {
  return request('/blog/me/oauth-bindings', { signal })
}

/**
 * 解除指定第三方平台的账号绑定
 *
 * @param {string} source 第三方平台标识
 * @returns {Promise<object>} 解绑结果业务数据
 */
export function unbindOAuth(source) {
  return request(`/blog/me/oauth-bindings/${encodeURIComponent(source)}`, { method: 'DELETE' })
}
