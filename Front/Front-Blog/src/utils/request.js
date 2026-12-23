/**
 * 博客请求入口
 * 校验响应和外部链接，统一处理登录失效、请求取消与错误提示。
 */
import axios, { AxiosHeaders } from 'axios'

export const apiRoot = '/api/v1'
export const http = axios.create({
  baseURL: apiRoot,
  timeout: 15000,
  withCredentials: true,
  headers: { Accept: 'application/json', 'Cache-Control': 'no-cache' },
  // 所有 HTTP 状态都交给业务层处理，保留限流提示和会话检查。
  validateStatus: () => true,
})

const localReads = new Set([
  '/blog/messages', '/blog/profile', '/blog/statistics', '/blog/configs', '/blog/music',
  '/blog/categories', '/blog/tags', '/blog/social-links', '/blog/me', '/blog/me/comments',
  '/blog/me/messages', '/blog/me/liked-articles', '/blog/me/rss-subscription',
  '/blog/me/oauth-bindings', '/blog/me/capabilities', '/blog/auth/captcha',
  '/blog/auth/math-captcha', '/blog/auth/oauth/providers',
])

let onFailure = () => {}

/**
 * 注册请求错误处理，让各端显示异常页；请求仍返回原错误，供调用方清理和提示。
 * @param {Function} [handler] 全局错误处理函数
 * @returns {void}
 */
export function setRequestFailureHandler(handler = () => {}) {
  onFailure = handler
}

/**
 * 报告请求错误，认证限流和局部请求失败由当前界面提示。
 * @param {Error} error 请求异常
 * @param {string} path 接口路径
 * @param {string} method 请求方法
 * @returns {Error} 原始错误
 */
export function reportRequestFailure(error, path, method) {
  const route = path.split('?')[0]
  if (error.status === 429 && route.startsWith('/blog/auth/')) {
    return error
  }
  // 可独立重试的区块在原位置报错，保留编辑内容和其他已成功加载的区块。
  const localRead = localReads.has(route) || /^\/blog\/articles\/[1-9]\d*\/comments$/.test(route)
  if (error.code !== 'ACCESS_BLOCKED' && method === 'GET' && localRead) {
    return error
  }
  // 友链申请的查询、提交和删除在友链页内局部反馈，站点封禁仍显示全局错误页。
  if (error.code !== 'ACCESS_BLOCKED' && /^\/blog\/me\/link-application(?:\/[1-9]\d*)?$/.test(route)) {
    return error
  }
  if (error.code === 'ACCESS_BLOCKED' || !/^\/blog\/analytics\/(page-views|online\/tickets)$/.test(route)) {
    onFailure(error)
  }
  return error
}

/**
 * 校验验证码标识，使用独立于业务 ID 的 43 位 URL 安全字符。
 * @param {unknown} value 待检查的标识
 * @returns {boolean} 是否符合验证码标识格式
 */
export const isCaptchaId = (value) => typeof value === 'string' && /^[A-Za-z0-9_-]{43}$/.test(value)

/**
 * 验证码标识独立于业务 ID；只接受 PNG Data URI，不接收外部图片地址。
 * @param {unknown} value 接口返回的验证码
 * @returns {object} 图形验证码
 */
export function validateCaptcha(value) {
  if (!value || !isCaptchaId(value.captchaId) || value.expiresIn !== 120
    || typeof value.imageBase64 !== 'string'
    || !/^data:image\/png;base64,[A-Za-z0-9+/]+={0,2}$/.test(value.imageBase64)) {
    throw new Error('验证码响应格式不正确，请重新获取。')
  }
  return value
}

/**
 * 校验算术题响应，只接收一至九的加减乘题，不包含答案。
 * @param {unknown} value 接口返回的题目
 * @returns {object} 算术验证码
 */
export function validateArithmeticCaptcha(value) {
  if (!value || !isCaptchaId(value.captchaId) || value.expiresIn !== 120
    || typeof value.question !== 'string' || !/^[1-9] [+×-] [1-9] = \?$/.test(value.question)) {
    throw new Error('验证题目响应格式不正确，请重新获取。')
  }
  return value
}

/**
 * 发送图形或算术验证码请求头，图形验证码保留开头的零。
 * @param {import('axios').AxiosHeaders} headers 待发送的请求头
 * @param {object} [captcha] 验证码标识和答案
 * @returns {void}
 */
export function setCaptchaHeaders(headers, captcha) {
  if (captcha === undefined) {
    return
  }
  if (!captcha || !isCaptchaId(captcha.captchaId) || typeof captcha.code !== 'string'
    || !/^(?:[0-9]{6}|[0-9]{1,2})$/.test(captcha.code)) {
    throw new Error('请获取验证码并填写图片中的数字或题目答案。')
  }
  headers.set('X-Captcha-Id', captcha.captchaId)
  headers.set('X-Captcha-Code', captcha.code)
}

/**
 * 检查外部链接，只允许 HTTP(S) 和相对路径；非法地址返回 undefined，使链接不可点击。
 * @param {unknown} value 待检查地址
 * @returns {string|undefined} 可访问的链接
 */
export const safeLink = (value) => {
  if (typeof value !== 'string' || !value.trim()) {
    return undefined
  }
  try {
    const url = new URL(value, 'https://local.invalid')
    return ['http:', 'https:'].includes(url.protocol) ? value : undefined
  } catch {
    return undefined
  }
}

/** 独立上报实例，使用 fetch 适配器确保同源请求也不携带会话 Cookie。 */
export const notFoundHttp = axios.create({
  adapter: 'fetch',
  withCredentials: false,
  timeout: 5000,
})

/**
 * 只上报 SPA 未知路由；不用业务请求层，避免上报失败再触发错误页或自动重试。
 * @param {string} root 接口根路径
 * @param {string} site 站点代号
 * @returns {Promise<void>}
 */
export async function reportNotFound(root, site) {
  try {
    await notFoundHttp.post(`${root}/${site}/security/not-found`, null)
  } catch {
    // 上报失败不影响当前错误页，也不再发送新请求。
  }
}

let sessionVersion = 0
let sessionUserId = () => null
let onExpired = () => {}
let onAccountChanged = () => {}

/**
 * 从当前页面状态读取预期账号，并处理服务端会话变化。
 * @param {Function} readUserId 读取当前用户ID
 * @param {Function} expired 会话失效回调
 * @param {Function} accountChanged 账号切换回调
 * @returns {void}
 */
export function bindSessionState(readUserId, expired, accountChanged) {
  sessionUserId = readUserId
  onExpired = expired
  onAccountChanged = accountChanged
}

/**
 * 标记登录状态已变化，之前发出的请求不能清理新登录状态。
 * @returns {void}
 */
export function invalidateSessionRequests() {
  sessionVersion += 1
}

/**
 * 校验业务 ID，接受 Long 范围内的正十进制字符串。
 * @param {unknown} value 待检查的值
 * @returns {boolean} 是否为有效ID
 */
export function isId(value) {
  return typeof value === 'string' && /^[1-9]\d{0,18}$/.test(value)
    && BigInt(value) <= 9223372036854775807n
}

/**
 * 校验公开网页地址，只允许不含用户名和密码的绝对 HTTP(S) 地址。
 * @param {unknown} value 待检查的地址
 * @returns {boolean} 是否允许访问
 */
export function isWebUrl(value) {
  if (typeof value !== 'string' || !/^https?:\/\//i.test(value)
    || /\p{Cc}/u.test(value) || [...value].length > 2048) {
    return false
  }
  try {
    const url = new URL(value)
    return ['http:', 'https:'].includes(url.protocol) && !url.username && !url.password
  } catch {
    return false
  }
}

const publicAttachment = /^\/api\/v1\/blog\/articles\/[1-9]\d*\/files\/[1-9]\d*\/content$/
const musicAttachment = /^\/api\/v1\/blog\/music\/files\/[1-9]\d*\/content$/
const linkKeys = new Set([
  'avatar', 'coverUrl', 'audioUrl', 'lyricUrl', 'originalUrl',
  'website', 'githubUrl', 'authorizationUrl', 'url',
])

/**
 * 仅拦截响应中危险协议或非法格式的链接字段，防止 XSS 与凭据注入。
 * @param {unknown} value 当前字段值
 * @param {string} [key] 字段名
 * @returns {void}
 */
function validateSafeLinks(value, key = '') {
  if (value === null || value === undefined) {
    return
  }
  if (linkKeys.has(key)
    && !isWebUrl(value)
    && !(key === 'coverUrl' && publicAttachment.test(value))
    && !(['coverUrl', 'audioUrl', 'lyricUrl'].includes(key) && musicAttachment.test(value))
    && !(key === 'url' && typeof value === 'string' && /^mailto:[^\s@?#]+@[^\s@?#]+\.[^\s@?#]+$/.test(value))) {
    throw new Error('接口返回了不支持的链接。')
  }
  if (typeof value === 'object') {
    for (const [field, child] of Object.entries(value)) {
      validateSafeLinks(child, field)
    }
  }
}

class ApiError extends Error {
  constructor(message, status, code) {
    super(message)
    this.status = status
    this.code = code
  }
}

/**
 * 发送博客请求，统一读取 Result 响应、处理登录失效和 Retry-After 等待提示，不自动重试写请求。
 * @param {string} path 相对于API根目录的路径
 * @param {object} [options] 请求配置、正文和验证码
 * @returns {Promise<object>} 业务数据
 */
export async function request(path, {
  body, captcha, expectedUserId, rateLimitInForm = false, method = 'GET', signal
} = {}) {
  // 1. 校验验证码，记录发起请求时的会话。
  // 纯公开内容不依赖会话。讨论、统计和受保护入口才按当前账号核验。
  const route = path.split('?')[0]
  const accountBound = /^\/blog\/(?:me(?:\/|$)|messages$|articles\/[1-9]\d*\/(?:comments|like)$|analytics\/|auth\/(?:logout|oauth\/))/.test(route)
  if (expectedUserId === undefined && accountBound) {
    expectedUserId = sessionUserId()
  }
  const headers = new AxiosHeaders()
  setCaptchaHeaders(headers, captcha)
  if (expectedUserId) {
    headers.set('X-Expected-User-Id', expectedUserId)
  }
  if (body !== undefined) {
    headers.set('Content-Type', 'application/json')
  }
  const requestSessionVersion = sessionVersion

  // 2. 只将连接失败上报为网络错误，取消请求交给组件处理。
  let response
  try {
    response = await http.request({ signal, url: path, method, headers, data: body })
  } catch (error) {
    if (axios.isCancel(error) || error?.code === 'ERR_CANCELED') {
      throw new DOMException(error.message, 'AbortError')
    }
    if (error.name === 'AbortError') {
      throw error
    }
    throw reportRequestFailure(new Error('暂时无法连接服务器，请检查网络后重试。'), path, method)
  }

  // 3. 限流响应即使没有 JSON，也按 Retry-After 提示等待。
  const result = response.data
  if (response.status === 429) {
    const seconds = response.headers.get('Retry-After')
    const prefix = typeof result?.msg === 'string' && result.msg.includes('友链申请次数')
      ? result.msg
      : '请求过于频繁'
    const error = new ApiError(/^\d+$/.test(seconds || '')
      ? `${prefix}，请等待 ${seconds} 秒后重试。`
      : `${prefix}，请稍后重试。`, 429, 'RATE_LIMITED')
    const delay = Number(seconds)
    error.retryAfter = Number.isSafeInteger(delay) && delay > 0 ? delay : 60
    throw rateLimitInForm ? error : reportRequestFailure(error, path, method)
  }
  const ok = response.status >= 200 && response.status < 300
  if (!result || Object.getPrototypeOf(result) !== Object.prototype || !Object.keys(result).length) {
    const error = new Error(`服务器返回异常（HTTP ${response.status}）。`)
    throw ok || response.status >= 500 ? reportRequestFailure(error, path, method) : error
  }
  if (!ok || result.code !== 'OK') {
    if (response.status === 401 && result?.code === 'UNAUTHENTICATED'
      && requestSessionVersion === sessionVersion) {
      onExpired()
    }
    if (response.status === 409 && result?.code === 'SESSION_ACCOUNT_CHANGED'
      && requestSessionVersion === sessionVersion) {
      onAccountChanged()
    }
    const message = typeof result?.msg === 'string' && result.msg.trim() ? result.msg : `请求失败（HTTP ${response.status}）。`
    const error = new ApiError(message, response.status, result?.code)
    if (Array.isArray(result.errors)) {
      error.fields = result.errors.filter(item => typeof item?.field === 'string' && typeof item.message === 'string')
    }
    throw response.status >= 500 || result?.code === 'ACCESS_BLOCKED' ? reportRequestFailure(error, path, method) : error
  }

  // 账号切换后，旧请求即使成功也不能更新新账号的数据或触发后续操作。
  if (expectedUserId && requestSessionVersion !== sessionVersion) {
    throw new ApiError('登录账号已变化，请核对当前账号后重新确认。', 409, 'SESSION_ACCOUNT_CHANGED')
  }

  // 4. 校验统一响应封装、验证码和危险外链。
  if (!Object.hasOwn(result, 'data') || !Array.isArray(result.errors)) {
    throw new Error('服务器返回的数据异常，请刷新页面后重试；仍失败时请联系站点管理员。')
  }
  if (route === '/blog/auth/captcha') {
    validateCaptcha(result.data)
  }
  if (route === '/blog/auth/math-captcha') {
    validateArithmeticCaptcha(result.data)
  }
  validateSafeLinks(result.data)
  return { data: result.data }
}

/**
 * 拼接非空查询条件，保留数字 0 和字符串 ID。
 * @param {object} [params] 查询条件
 * @returns {string} 带问号的查询串或空串
 */
export function queryString(params = {}) {
  const query = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) {
    if (value !== '' && value !== null && value !== undefined) {
      query.set(key, String(value))
    }
  }
  return query.size ? `?${query}` : ''
}

/**
 * 分页计数保留字符串，只将普通页码作为数字使用。
 * @param {string} path 列表路径
 * @param {object} [params] 分页和筛选条件
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 分页数据
 */
export async function getPage(path, params = {}, signal) {
  const { data } = await request(`${path}${queryString(params)}`, { signal })
  if (!data || !Array.isArray(data.records)) {
    throw new Error('分页数据加载异常，请重新加载或联系站点管理员。')
  }
  return data
}

/**
 * 读取 URL 中的页码，无效值回到第一页，最大取 100000。
 * @param {unknown} value 路由页码
 * @returns {number} 有效页码
 */
export function pageNumber(value) {
  if (typeof value !== 'string' || !/^[1-9]\d{0,5}$/.test(value)) {
    return 1
  }
  return Math.min(Number(value), 100000)
}
