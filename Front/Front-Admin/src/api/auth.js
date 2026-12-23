/**
 * 认证与个人账号接口模块 - 提供后台登录、退出、会话核验、个人资料维护及第三方 OAuth 绑定接口
 * 配合会话状态存储与登录/账号设置页面完成身份认证、验证码校验、权限拉取和第三方账号管理
 */
import { request } from '../utils/request.js'

/**
 * 查询当前登录账号的基本资料
 * 常用于页面刷新后向服务端核验当前会话对应的真实用户
 *
 * @param {Object} [options] 附加请求选项（如 expectedUserId、fatalFailure、signal 等）
 * @returns {Promise<Object>} 包含当前用户资料的响应数据
 */
export function getCurrentUser(options) {
  return request('/admin/me', options)
}

/**
 * 查询当前账号拥有的权限码、角色码与数据范围
 *
 * @param {Object} [options] 附加请求选项（如 expectedUserId、fatalFailure、signal 等）
 * @returns {Promise<Object>} 包含权限码列表与数据范围映射的响应数据
 */
export function getCapabilities(options) {
  return request('/admin/me/capabilities', options)
}

/**
 * 查询当前账号可访问的后台菜单树
 *
 * @param {Object} [options] 附加请求选项（如 expectedUserId、fatalFailure、signal 等）
 * @returns {Promise<Object>} 包含菜单树结构的响应数据
 */
export function getMenus(options) {
  return request('/admin/me/menus', options)
}

/**
 * 查询当前账号已绑定的第三方平台列表
 * 收到响应后会校验返回结构，防止异常数据污染账号安全页面
 *
 * @param {Object} [options] 附加请求选项
 * @returns {Promise<Object>} 校验通过的第三方绑定列表响应数据
 */
export async function getBindings(options) {
  // 1. 请求当前账号的第三方绑定记录
  const result = await request('/admin/me/oauth-bindings', options)
  // 2. 校验返回数据必须为数组且每项包含字符串形式的平台标识
  if (!Array.isArray(result.data) || !result.data.every((item) => typeof item?.source === 'string')) {
    throw new Error('第三方绑定数据异常，请重新加载。')
  }
  return result
}

/**
 * 查询后台支持的第三方登录与绑定平台列表
 * 对每项的 source 与 displayName 做结构校验，避免渲染出不可点击的异常按钮
 *
 * @param {Object} [options] 附加请求选项
 * @returns {Promise<Object>} 校验通过的第三方平台列表响应数据
 */
export async function getProviders(options) {
  // 1. 拉取后端已配置的第三方 OAuth 平台清单
  const result = await request('/admin/auth/oauth/providers', options)
  // 2. 校验列表格式及必填字段，确保平台编码与展示名称完整有效
  if (
    !Array.isArray(result.data) ||
    !result.data.every(
      (item) => typeof item?.source === 'string' && item.source && typeof item.displayName === 'string'
    )
  ) {
    throw new Error('第三方平台数据异常，请重新加载。')
  }
  return result
}

/**
 * 退出当前后台会话
 * 服务端注销凭证后，由调用方负责清空前端登录态并通知其他标签页
 *
 * @returns {Promise<Object>} 退出操作响应数据
 */
export function logout() {
  return request('/admin/auth/logout', { method: 'POST' })
}

/**
 * 局部更新当前账号的个人资料
 * 仅提交发生变化的字段，避免意外覆盖未修改的资料项
 *
 * @param {Object} body 待更新的个人资料变更字段
 * @returns {Promise<Object>} 更新后的个人资料响应数据
 */
export function updateProfile(body) {
  return request('/admin/me/profile', { method: 'PATCH', body })
}

/**
 * 修改或清除当前账号的登录密码
 * 清除密码时使用 DELETE 方法，新增或修改密码时使用 PUT 方法
 *
 * @param {boolean} clear 是否清除已有密码（仅适用于已绑定其他登录方式的账号）
 * @param {Object} body 密码操作所需校验字段与新密码
 * @returns {Promise<Object>} 密码更新结果响应数据
 */
export function changePassword(clear, body) {
  return request('/admin/me/password', { method: clear ? 'DELETE' : 'PUT', body })
}

/**
 * 解除当前账号与指定第三方平台的绑定关系
 * 平台标识会先按路径段编码，防止特殊字符破坏接口路径
 *
 * @param {string} source 第三方平台标识
 * @returns {Promise<Object>} 解绑操作响应数据
 */
export function unbind(source) {
  return request(`/admin/me/oauth-bindings/${encodeURIComponent(source)}`, { method: 'DELETE' })
}

/**
 * 使用一次性授权票据兑换第三方登录或绑定结果
 * 绑定场景下必须传入发起绑定时的账号 ID，防止中途切号导致绑定到错误账号
 *
 * @param {string} ticket 授权回调返回的一次性票据
 * @param {string} [expectedUserId] 发起绑定时锁定的后台账号 ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 包含授权操作类型与会话结果的响应数据
 */
export function exchange(ticket, expectedUserId, signal) {
  return request('/admin/auth/oauth/exchange', { method: 'POST', body: { ticket }, expectedUserId, signal })
}

/**
 * 获取后台登录或发送邮件所需的图形验证码
 * 触发限流时交由表单局部展示提示，不弹出全屏错误页
 *
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 包含 captchaId、有效期与 PNG 图片数据的响应数据
 */
export function getCaptcha(signal) {
  return request('/admin/auth/captcha', { signal, rateLimitInForm: true })
}

/**
 * 个人资料修改邮箱时发送验证码的接口路径
 * 供换绑邮箱表单复用统一的验证码发送组件
 */
export const emailCodePath = '/admin/me/email-change-code'

/**
 * 向服务端申请指定第三方平台的授权跳转地址
 * 同时支持登录（LOGIN）与绑定（BIND）两种流程，绑定时会校验发起账号一致
 *
 * @param {string} source 第三方平台标识
 * @param {string} operation 授权操作类型（LOGIN 或 BIND）
 * @param {string} [expectedUserId] 发起绑定时锁定的后台账号 ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 包含第三方授权页地址的响应数据
 */
export function authorize(source, operation, expectedUserId, signal) {
  return request(`/admin/auth/oauth/${encodeURIComponent(source)}/authorize`, {
    method: 'POST',
    body: { operation },
    expectedUserId,
    signal
  })
}

/**
 * 使用邮箱验证码或账号密码执行后台登录
 * 请求头会附带图形验证码校验信息，由服务端完成人机校验与凭据认证
 *
 * @param {boolean} emailLogin 为 true 时走邮箱验证码登录，否则走账号密码登录
 * @param {Object} body 登录凭据表单字段
 * @param {Object} captcha 图形验证码标识与用户输入的六位数字
 * @returns {Promise<Object>} 登录成功后的用户信息与会话有效期响应数据
 */
export function login(emailLogin, body, captcha) {
  const path = emailLogin ? '/admin/auth/email-login' : '/admin/auth/login'
  return request(path, { method: 'POST', body, captcha })
}

/**
 * 发送后台邮箱登录验证码
 * 触发限流时将等待秒数交由表单倒计时展示，不跳转全局异常页
 *
 * @param {string} email 目标收件邮箱
 * @param {Object} captcha 图形验证码标识与用户输入的六位数字
 * @returns {Promise<Object>} 发送结果响应数据
 */
export function sendEmailCode(email, captcha) {
  return request('/admin/auth/email-code', {
    method: 'POST',
    body: { email },
    captcha,
    rateLimitInForm: true,
  })
}
