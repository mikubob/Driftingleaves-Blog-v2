import { request } from '../utils/request.js'

/** 获取图形或算术验证码，图形验证码的限流提示由表单处理。 */
export function getCaptcha(arithmetic, signal) {
  return request(arithmetic ? '/blog/auth/math-captcha' : '/blog/auth/captcha', {
    signal, rateLimitInForm: !arithmetic,
  })
}

/** 注册账号。 */
export function registerAccount(body, captcha) {
  return request('/blog/auth/register', { method: 'POST', body, captcha })
}

/** 使用密码登录。 */
export function loginWithPassword(body, captcha) {
  return request('/blog/auth/login', { method: 'POST', body, captcha })
}

/** 使用邮箱验证码登录。 */
export function loginWithEmail(body, captcha) {
  return request('/blog/auth/email-login', { method: 'POST', body, captcha })
}

/** 发送注册或登录验证码。 */
export function requestEmailCode(body, captcha) {
  return request('/blog/auth/email-code', { method: 'POST', body, captcha, rateLimitInForm: true })
}

/** 退出当前会话。 */
export function logoutAccount() {
  return request('/blog/auth/logout', { method: 'POST' })
}

/** 获取可用的第三方登录平台。 */
export function getOAuthProviders(signal) {
  return request('/blog/auth/oauth/providers', { signal })
}

/** 获取第三方登录或绑定的授权地址。 */
export function authorizeOAuth(source, operation) {
  return request(`/blog/auth/oauth/${encodeURIComponent(source)}/authorize`, {
    method: 'POST', body: { operation },
  })
}

/** 兑换第三方登录或绑定票据。 */
export function exchangeOAuthTicket(ticket) {
  return request('/blog/auth/oauth/exchange', { method: 'POST', body: { ticket } })
}

/** 获取第三方账号绑定列表。 */
export function getOAuthBindings(signal) {
  return request('/blog/me/oauth-bindings', { signal })
}

/** 解除第三方账号绑定。 */
export function unbindOAuth(source) {
  return request(`/blog/me/oauth-bindings/${encodeURIComponent(source)}`, { method: 'DELETE' })
}
