import axios from 'axios'
import { reportRequestFailure } from './requestFailure.mjs'

/** HTTP 请求和在线连接共用同一个接口根路径。 */
export const apiRoot = `${(import.meta.env?.VITE_API_ORIGIN || '').replace(/\/$/, '')}/api/v1`

/** 公开请求不携带凭据，使用 fetch 适配器确保同源和跨域均匿名，所有 HTTP 状态交给请求入口统一处理。 */
export const http = axios.create({
  baseURL: apiRoot,
  adapter: 'fetch',
  timeout: 15000,
  withCredentials: false,
  headers: { Accept: 'application/json' },
  validateStatus: () => true
})

/**
 * 检查字段是否为字符串。
 * @param {unknown} value 待校验的字段值
 * @returns {boolean} 是否通过校验
 */
const isText = (value) => typeof value === 'string'

/** 昵称、链接名称和错误提示需要可读文本，空白不能作为有效内容。 */
const hasText = (value) => isText(value) && value.trim().length > 0

/**
 * 按协议的 Unicode 字符上限校验文本，分别处理允许空串和允许 null 的字段。
 * @param {number} max 最大字符数
 * @param {{nullable?: boolean, empty?: boolean}} [options] 允许的空值形式
 */
export function textField(max, { nullable = false, empty = false } = {}) {
  return (value) => {
    if (value === null) {
      return nullable
    }
    return (empty ? isText(value) : hasText(value)) && Array.from(value).length <= max
  }
}
/**
 * 检查字段是否为网页地址或 null。
 * @param {unknown} value 待校验的字段值
 * @returns {boolean} 是否通过校验
 */
export const isNullableWebUrl = (value) => value === null || isWebUrl(value)
/**
 * 检查字段是否为正整数形式的 64 位有符号 ID 字符串。
 * @param {unknown} value 待校验的字段值
 * @returns {boolean} 是否通过校验
 */
export const isId = (value) =>
  isText(value) &&
  /^[1-9]\d{0,18}$/.test(value) &&
  (value.length < 19 || value <= '9223372036854775807')

/**
 * 检查字段是否为不带用户名和密码的 HTTP(S) 地址。
 * @param {unknown} value 待校验的字段值
 * @returns {boolean} 是否通过校验
 */
function isWebUrl(value) {
  if (
    !isText(value) ||
    Array.from(value).length > 2048 ||
    /\p{Cc}/u.test(value) ||
    !/^https?:\/\//i.test(value) ||
    /[\s\\]/.test(value)
  ) {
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
 * 检查字段是否为有效的邮箱格式。
 * @param {unknown} value 待校验的字段值
 * @returns {boolean} 是否通过校验
 */
export function isEmail(value) {
  return (
    isText(value) &&
    value.length <= 254 &&
    /^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?(?:\.[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?)+$/.test(
      value
    )
  )
}

/**
 * 检查字段是否为网页地址或不带参数和片段的邮件链接。
 * @param {unknown} value 待校验的字段值
 * @returns {boolean} 是否通过校验
 */
export function isSocialUrl(value) {
  if (isWebUrl(value)) {
    return true
  }
  if (!isText(value) || !value.startsWith('mailto:') || /[?#]/.test(value)) {
    return false
  }

  // 邮件客户端会解码地址，编码后的换行、额外收件人和参数也必须拒绝。
  try {
    const address = value.slice(7)
    if (!isEmail(address)) {
      return false
    }
    const email = decodeURIComponent(address)
    return !/[?#]/.test(email) && isEmail(email)
  } catch {
    return false
  }
}

/**
 * 检查字段是否为本地图标键、网页地址或 null。
 * @param {unknown} value 待校验的字段值
 * @returns {boolean} 是否通过校验
 */
export function isIcon(value) {
  return (
    value === null ||
    (isText(value) && ((value.length <= 2048 && /^[\w-]+$/.test(value)) || isWebUrl(value)))
  )
}

/**
 * 检查字段是否为真实存在的 YYYY-MM-DD 日期。
 * @param {unknown} value 待校验的字段值
 * @returns {boolean} 是否通过校验
 */
export function isDate(value) {
  if (!isText(value) || !/^[1-9]\d{3}-\d{2}-\d{2}$/.test(value)) {
    return false
  }

  const date = new Date(`${value}T00:00:00.000Z`)
  return !Number.isNaN(date.getTime()) && date.toISOString().slice(0, 10) === value
}

/** 校验服务端毫秒精度的 UTC 时间，不对审计字段做本地化转换。 */
export function isUtcTime(value) {
  return (
    isText(value) &&
    /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/.test(value) &&
    !Number.isNaN(Date.parse(value)) &&
    new Date(value).toISOString() === value
  )
}

/**
 * 逐项检查对象的指定字段，允许存在额外字段。
 * @param {unknown} value 待检查的对象
 * @param {Record<string, (value: unknown) => boolean>} fields 按字段名指定的校验函数
 * @returns {boolean} 指定字段是否全部通过校验
 */
export function matchesFields(value, fields) {
  return (
    value !== null &&
    typeof value === 'object' &&
    !Array.isArray(value) &&
    Object.entries(fields).every(([key, validate]) => validate(value[key]))
  )
}

/**
 * 响应不符合预期时抛出统一的格式错误。
 * @param {boolean} valid 响应是否通过校验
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
  // 4. 允许 data 为 null，但成功响应不能缺少该字段。
  assertResponse(
    isText(result.msg) &&
      Array.isArray(result.errors) &&
      result.errors.length === 0 &&
      Object.hasOwn(result, 'data')
  )
  return result.data
}
