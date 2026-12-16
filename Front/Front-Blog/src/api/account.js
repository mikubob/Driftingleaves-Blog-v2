import { getPage, request } from '../utils/request.js'

/** 获取当前账号，恢复会话时传入空账号以识别实际登录用户。 */
export function getCurrentUser({ signal, expectedUserId } = {}) {
  return request('/blog/me', { signal, expectedUserId })
}

/** 获取指定登录账号的权限。 */
export function getCapabilities(expectedUserId) {
  return request('/blog/me/capabilities', { expectedUserId })
}

/** 分页获取点赞、评论或留言记录。 */
export function getActivityPage(type, params, signal) {
  return getPage(`/blog/me/${type}`, params, signal)
}

/** 发送更换邮箱的验证码。 */
export function requestEmailChangeCode(email) {
  return request('/blog/me/email-change-code', {
    method: 'POST', body: { email }, rateLimitInForm: true,
  })
}

/** 按当前版本更新个人资料。 */
export function updateProfile(body, revision) {
  return request('/blog/me/profile', { method: 'PATCH', body, revision })
}

/** 设置或修改密码。 */
export function updatePassword(body) {
  return request('/blog/me/password', { method: 'PUT', body })
}
