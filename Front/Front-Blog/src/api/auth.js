import { request } from '../utils/request.js'

/**
 * 获取图形或算术验证码，图形验证码的限流提示由表单处理。
 * @param {boolean} arithmetic 是否获取算术题
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function getCaptcha(arithmetic, signal) {
  return request(arithmetic ? '/blog/auth/math-captcha' : '/blog/auth/captcha', {
    signal, rateLimitInForm: !arithmetic,
  })
}

/**
 * 注册账号。
 * @param {object} body 请求正文
 * @param {object} captcha 验证码标识与答案
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function registerAccount(body, captcha) {
  return request('/blog/auth/register', { method: 'POST', body, captcha })
}

/**
 * 使用密码登录。
 * @param {object} body 请求正文
 * @param {object} captcha 验证码标识与答案
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function loginWithPassword(body, captcha) {
  return request('/blog/auth/login', { method: 'POST', body, captcha })
}

/**
 * 使用邮箱验证码登录。
 * @param {object} body 请求正文
 * @param {object} captcha 验证码标识与答案
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function loginWithEmail(body, captcha) {
  return request('/blog/auth/email-login', { method: 'POST', body, captcha })
}

/**
 * 发送注册或登录验证码。
 * @param {object} body 请求正文
 * @param {object} captcha 验证码标识与答案
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function requestEmailCode(body, captcha) {
  return request('/blog/auth/email-code', { method: 'POST', body, captcha, rateLimitInForm: true })
}

/**
 * 退出当前会话。
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function logoutAccount() {
  return request('/blog/auth/logout', { method: 'POST' })
}

/**
 * 获取可用的第三方登录平台。
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function getOAuthProviders(signal) {
  return request('/blog/auth/oauth/providers', { signal })
}

/**
 * 获取第三方登录或绑定的授权地址。
 * @param {string} source 第三方平台标识
 * @param {string} operation 登录或绑定操作
 * @param {AbortSignal} [signal] 关闭授权窗口时取消请求
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function authorizeOAuth(source, operation, signal) {
  return request(`/blog/auth/oauth/${encodeURIComponent(source)}/authorize`, {
    method: 'POST', body: { operation }, signal,
  })
}

/**
 * 兑换第三方登录或绑定票据。
 * @param {string} ticket 一次性票据
 * @param {AbortSignal} [signal] 结束授权流程时取消请求
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function exchangeOAuthTicket(ticket, signal) {
  return request('/blog/auth/oauth/exchange', { method: 'POST', body: { ticket }, signal })
}

/**
 * 获取第三方账号绑定列表。
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function getOAuthBindings(signal) {
  return request('/blog/me/oauth-bindings', { signal })
}

/**
 * 解除第三方账号绑定。
 * @param {string} source 第三方平台标识
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function unbindOAuth(source) {
  return request(`/blog/me/oauth-bindings/${encodeURIComponent(source)}`, { method: 'DELETE' })
}
