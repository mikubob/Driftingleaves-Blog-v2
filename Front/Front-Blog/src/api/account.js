import { getPage, request } from '../utils/request.js'

/**
 * 获取当前账号，恢复会话时传入空账号以识别实际登录用户。
 * @param {object} [options] 取消信号和预期用户ID，传空ID时核验当前会话
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function getCurrentUser({ signal, expectedUserId } = {}) {
  return request('/blog/me', { signal, expectedUserId })
}

/**
 * 获取指定登录账号的权限。
 * @param {string} expectedUserId 预期登录用户的字符串ID
 * @param {AbortSignal} [signal] 身份核验取消信号
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function getCapabilities(expectedUserId, signal) {
  return request('/blog/me/capabilities', { expectedUserId, signal })
}

/**
 * 分页获取点赞、评论或留言记录。
 * @param {string} type 列表类型
 * @param {object} params 分页或筛选条件
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 分页数据，记录总数和总页数为字符串
 */
export function getActivityPage(type, params, signal) {
  return getPage(`/blog/me/${type}`, params, signal)
}

/**
 * 发送更换邮箱的验证码。
 * @param {string} email 目标邮箱
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function requestEmailChangeCode(email) {
  return request('/blog/me/email-change-code', {
    method: 'POST', body: { email }, rateLimitInForm: true,
  })
}

/** 只提交发生变化的资料字段。可空项清空传 null，验证码只跟随新邮箱。 */
export function profileChanges(form, original) {
  const fields = {
    nickname: form.nickname.trim(),
    email: form.email.trim().toLowerCase() || null,
    avatar: form.avatar.trim() || null,
    intro: form.intro.trim() || null,
  }
  const changes = {}
  for (const [key, value] of Object.entries(fields)) {
    if (value !== original[key]) {
      changes[key] = value
    }
  }
  if (changes.email) {
    changes.emailCode = form.emailCode
  }
  return changes
}

/**
 * 按当前版本更新个人资料。
 * @param {object} body 请求正文
 * @param {string} revision 详情返回的带引号版本号
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function updateProfile(body, revision) {
  return request('/blog/me/profile', { method: 'PATCH', body, revision })
}

/**
 * 设置或修改密码。
 * @param {object} body 请求正文
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function updatePassword(body) {
  return request('/blog/me/password', { method: 'PUT', body })
}
