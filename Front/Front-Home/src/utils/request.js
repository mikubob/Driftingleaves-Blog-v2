/**
 * 主页请求入口
 * 公开请求不携带身份凭据，集中校验响应并处理限流和服务异常。
 */
import axios from 'axios'

/** HTTP 请求和在线连接共用同一个接口根路径。 */
export const apiRoot = `${(import.meta.env?.VITE_API_ORIGIN || '').replace(/\/$/, '')}/api/v1`

let onFailure = () => {}

/**
 * 注册主页请求失败回调，卸载时不传参数即可解除。
 * @param {(error: Error) => void} [handler] 页面错误处理函数
 * @returns {void}
 */
export function setRequestFailureHandler(handler = () => {}) {
  onFailure = handler
}

/**
 * 通知主页显示错误页，普通统计错误仅交给调用方处理。
 * @param {Error & {code?: string}} error 请求错误
 * @param {string} path 请求路径
 * @returns {Error} 原始错误
 */
export function reportRequestFailure(error, path) {
  const route = path.split('?')[0]
  if (
    error.code === 'ACCESS_BLOCKED' ||
    !/^\/home\/analytics\/(page-views|online\/tickets)$/.test(route)
  ) {
    onFailure(error)
  }
  return error
}

/** 公开请求不携带凭据，使用 fetch 适配器确保同源和跨域均匿名，所有 HTTP 状态交给请求入口统一处理。 */
export const http = axios.create({
  baseURL: apiRoot,
  adapter: 'fetch',
  timeout: 15000,
  withCredentials: false,
  headers: { Accept: 'application/json' },
  validateStatus: () => true
})

const hasText = (value) => typeof value === 'string' && value.trim().length > 0

/**
 * 检查字段是否为不含用户名和密码的 HTTP(S) 地址。
 * @param {unknown} value 待校验的地址
 * @returns {boolean} 是否为安全的网页地址
 */
export function isSafeUrl(value) {
  if (typeof value !== 'string' || !/^https?:\/\//i.test(value) || /\p{Cc}|[\s\\]/u.test(value)) {
    return false
  }
  try {
    const url = new URL(value)
    return ['http:', 'https:'].includes(url.protocol) && !url.username && !url.password
  } catch {
    return false
  }
}

/**
 * 检查字段是否为安全的网页地址或无注入参数的 mailto 链接。
 * @param {unknown} value 待校验的社交链接
 * @returns {boolean} 是否允许跳转
 */
export function isSafeSocialUrl(value) {
  if (isSafeUrl(value)) {
    return true
  }
  if (typeof value !== 'string' || !value.startsWith('mailto:') || /[?#]/.test(value)) {
    return false
  }
  try {
    const address = decodeURIComponent(value.slice(7))
    return !/[?#\p{Cc}\s,]/u.test(address) && /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(address)
  } catch {
    return false
  }
}

/**
 * 校验服务端毫秒精度的 UTC 时间。
 * @param {unknown} value 待校验的时间字符串
 * @returns {boolean} 是否为合法 UTC 时间
 */
export function isUtcTime(value) {
  return (
    typeof value === 'string' &&
    /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/.test(value) &&
    !Number.isNaN(Date.parse(value)) &&
    new Date(value).toISOString() === value
  )
}

/**
 * 响应不符合基本结构时抛出统一格式错误。
 * @param {boolean} valid 响应是否有效
 * @returns {void}
 */
export function assertResponse(valid) {
  if (!valid) {
    throw new Error('接口数据格式异常，请稍后重试或联系站点管理员。')
  }
}

/**
 * 发送匿名请求并解析统一响应。
 * @param {string} path 相对 API 根路径的接口地址
 * @param {import('axios').AxiosRequestConfig} [options] 请求方法、数据和取消信号等配置
 * @returns {Promise<unknown>} 成功响应中的 data
 */
export async function request(path, options = {}) {
  // 1. 区分主动取消和网络异常，取消请求时不显示错误页。
  let response
  try {
    response = await http.request({ url: path, ...options })
  } catch (error) {
    if (axios.isCancel(error) || error?.code === 'ERR_CANCELED') {
      throw new DOMException(error.message, 'AbortError')
    }
    throw reportRequestFailure(new Error('暂时无法连接服务器，请检查网络后重试。'), path)
  }

  // 2. 先处理限流，即使响应体不是 JSON 也能提示等待时间。
  const { status, data: result } = response
  if (status === 429) {
    const seconds = response.headers.get('Retry-After')
    const wait = /^\d+$/.test(seconds || '') ? `请等待 ${seconds} 秒后重试。` : '请稍后重试。'
    const error = Object.assign(new Error(`访问过于频繁，${wait}`), {
      status: 429,
      code: 'RATE_LIMITED',
      retryAfter: Number(seconds) || 60
    })
    throw reportRequestFailure(error, path)
  }

  // 3. 检查响应体，再结合 HTTP 状态和业务码决定是否显示错误页。
  const ok = status >= 200 && status < 300
  if (
    !result ||
    typeof result !== 'object' ||
    Object.getPrototypeOf(result) !== Object.prototype ||
    Object.keys(result).length === 0
  ) {
    const error = Object.assign(new Error(`服务器返回异常（HTTP ${status}），请稍后重试。`), {
      status
    })
    throw ok || status >= 500 ? reportRequestFailure(error, path) : error
  }

  if (!ok || result.code !== 'OK') {
    const message = hasText(result.msg) ? result.msg : `请求失败（HTTP ${status}）。`
    const error = Object.assign(new Error(message), { status, code: result.code })
    throw status >= 500 || result.code === 'ACCESS_BLOCKED'
      ? reportRequestFailure(error, path)
      : error
  }

  // 4. 允许 data 为 null，但成功响应不能缺少统一封装字段。
  assertResponse(Array.isArray(result.errors) && Object.hasOwn(result, 'data'))
  return result.data
}
