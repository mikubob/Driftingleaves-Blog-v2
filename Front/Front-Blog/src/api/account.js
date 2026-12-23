/**
 * 账号接口模块 - 提供博客前台当前登录用户的资料、权限、活动记录与安全设置 API 封装
 * 涵盖登录态核验、前台操作权限读取、互动活动分页、换绑邮箱发码、资料变更提取与密码更新。
 */
import { getPage, request } from '../utils/request.js'

/**
 * 获取当前登录账号信息
 * 恢复会话时传入空预期账号 ID，由服务端根据 Cookie 识别实际登录用户。
 *
 * @param {object} [options] 请求选项，包含取消信号与预期用户 ID
 * @param {AbortSignal} [options.signal] 请求取消信号
 * @param {string|null} [options.expectedUserId] 预期用户 ID，为空时用于核验当前会话
 * @returns {Promise<object>} 当前账号业务数据
 */
export function getCurrentUser({ signal, expectedUserId } = {}) {
  return request('/blog/me', { signal, expectedUserId })
}

/**
 * 获取指定登录账号的前台操作权限列表
 *
 * @param {string} expectedUserId 预期登录用户的字符串 ID
 * @param {AbortSignal} [signal] 身份核验取消信号
 * @returns {Promise<object>} 权限码集合等业务数据
 */
export function getCapabilities(expectedUserId, signal) {
  return request('/blog/me/capabilities', { expectedUserId, signal })
}

/**
 * 分页获取当前账号的互动活动记录
 * 支持查询点赞文章、发表评论或站点留言记录。
 *
 * @param {string} type 活动列表类型（如 liked-articles、comments、messages）
 * @param {object} params 分页或筛选条件
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 分页数据，记录总数和总页数均为字符串
 */
export function getActivityPage(type, params, signal) {
  return getPage(`/blog/me/${type}`, params, signal)
}

/**
 * 发送更换绑定邮箱的验证码
 * 触发限流时交由表单内局部提示，不跳转全局错误页。
 *
 * @param {string} email 目标新邮箱地址
 * @returns {Promise<object>} 发送结果业务数据
 */
export function requestEmailChangeCode(email) {
  return request('/blog/me/email-change-code', {
    method: 'POST', body: { email }, rateLimitInForm: true,
  })
}

/**
 * 提取发生变化的个人资料字段，用于增量提交
 * 可空字段清空后统一转为 null，邮箱验证码仅在邮箱发生变更且非空时随表单提交。
 *
 * @param {object} form 当前表单输入数据
 * @param {object} original 账号原始资料数据
 * @returns {object} 仅包含已变更字段的提交载荷
 */
export function profileChanges(form, original) {
  // 1. 清洗表单字段：去除首尾空白，邮箱统一转小写，空可选项转为 null
  const fields = {
    nickname: form.nickname.trim(),
    email: form.email.trim().toLowerCase() || null,
    avatar: form.avatar.trim() || null,
    intro: form.intro.trim() || null,
  }
  // 2. 逐项对比原始资料，只保留实际发生变化的字段
  const changes = {}
  for (const [key, value] of Object.entries(fields)) {
    if (value !== original[key]) {
      changes[key] = value
    }
  }
  // 3. 仅当提交了新的非空邮箱时，才附带邮箱验证码
  if (changes.email) {
    changes.emailCode = form.emailCode
  }
  return changes
}

/**
 * 增量更新当前账号的个人资料
 *
 * @param {object} body 包含已变更字段的请求正文
 * @returns {Promise<object>} 更新后的资料业务数据
 */
export function updateProfile(body) {
  return request('/blog/me/profile', { method: 'PATCH', body })
}

/**
 * 设置初始密码或修改当前账号密码
 *
 * @param {object} body 密码修改请求正文
 * @returns {Promise<object>} 操作结果业务数据
 */
export function updatePassword(body) {
  return request('/blog/me/password', { method: 'PUT', body })
}
