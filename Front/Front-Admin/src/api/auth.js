import { request } from '../utils/request.js'

/**
 * 查询当前用户。
 * @param {Object} [options] 请求选项
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function getCurrentUser(options) {
  return request('/admin/me', options)
}

/**
 * 查询当前账号能力。
 * @param {Object} [options] 请求选项
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function getCapabilities(options) {
  return request('/admin/me/capabilities', options)
}

/**
 * 查询当前账号菜单。
 * @param {Object} [options] 请求选项
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function getMenus(options) {
  return request('/admin/me/menus', options)
}

/**
 * 查询第三方绑定。
 * @param {Object} [options] 请求选项
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function getBindings(options) {
  return request('/admin/me/oauth-bindings', options)
}

/**
 * 查询第三方平台。
 * @param {Object} [options] 请求选项
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function getProviders(options) {
  return request('/admin/auth/oauth/providers', options)
}

/**
 * 退出登录。
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function logout() {
  return request('/admin/auth/logout', { method: 'POST' })
}

/**
 * 修改个人资料。
 * @param {Object} body 提交字段
 * @param {string} revision 详情返回的带引号版本
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function updateProfile(body, revision) {
  return request('/admin/me/profile', { method: 'PATCH', body, revision })
}

/**
 * 清除或更新密码。
 * @param {boolean} clear 是否清除密码
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function changePassword(clear, body) {
  return request('/admin/me/password', { method: clear ? 'DELETE' : 'PUT', body })
}

/**
 * 解绑第三方账号。
 * @param {string} source 第三方平台标识
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function unbind(source) {
  return request(`/admin/me/oauth-bindings/${encodeURIComponent(source)}`, { method: 'DELETE' })
}

/**
 * 兑换第三方授权结果。
 * @param {string} ticket 一次性授权票据
 * @param {string} expectedUserId 发起操作时的账号ID
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function exchange(ticket, expectedUserId) {
  return request('/admin/auth/oauth/exchange', { method: 'POST', body: { ticket }, expectedUserId })
}

export const captchaPath = '/admin/auth/captcha'
export const emailCodePath = '/admin/me/email-change-code'

/**
 * 发起第三方登录或绑定。
 * @param {string} source 第三方平台标识
 * @param {string} operation 操作类型
 * @param {string} expectedUserId 发起操作时的账号ID
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function authorize(source, operation, expectedUserId) {
  return request(`/admin/auth/oauth/${encodeURIComponent(source)}/authorize`, {
    method: 'POST',
    body: { operation },
    expectedUserId,
  })
}

/**
 * 使用邮箱验证码或账号密码登录。
 * @param {boolean} emailLogin 是否使用邮箱验证码
 * @param {Object} body 提交字段
 * @param {Object} captcha 验证码标识与输入值
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function login(emailLogin, body, captcha) {
  const path = emailLogin ? '/admin/auth/email-login' : '/admin/auth/login'
  return request(path, { method: 'POST', body, captcha })
}

/**
 * 发送登录验证码，由表单显示限流倒计时。
 * @param {string} email 收件邮箱
 * @param {Object} captcha 验证码标识与输入值
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function sendEmailCode(email, captcha) {
  return request('/admin/auth/email-code', {
    method: 'POST',
    body: { email },
    captcha,
    rateLimitInForm: true,
  })
}
