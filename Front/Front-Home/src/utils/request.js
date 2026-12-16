import axios from 'axios'
import { reportRequestFailure } from '../shared/requestFailure.mjs'

export const apiRoot = `${(import.meta.env?.VITE_API_ORIGIN || '').replace(/\/$/, '')}/api/v1`

/** 公开请求不携带凭据，使用 fetch 适配器确保同源和跨域均匿名，所有 HTTP 状态交给请求入口统一处理。 */
export const http = axios.create({
  baseURL: apiRoot,
  adapter: 'fetch',
  timeout: 15000,
  withCredentials: false,
  headers: { Accept: 'application/json' },
  validateStatus: () => true,
})

export const isText = (value) => typeof value === 'string'
export const isNullableText = (value) => value === null || isText(value)
export const isNullableWebUrl = (value) => value === null || isWebUrl(value)
export const isId = (value) => isText(value) && /^[1-9]\d{0,18}$/.test(value)
  && BigInt(value) <= 9223372036854775807n

export function isWebUrl(value) {
  if (!isText(value)) {
    return false
  }

  try {
    const url = new URL(value)
    return ['http:', 'https:'].includes(url.protocol) && !url.username && !url.password
  } catch {
    return false
  }
}

export function isEmail(value) {
  return isText(value) && /^[A-Za-z0-9.!#$%&'*+\/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?(?:\.[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?)+$/.test(value)
}

export function isSocialUrl(value) {
  return isWebUrl(value) || (isText(value) && value.startsWith('mailto:')
    && !/[?#]/.test(value) && isEmail(value.slice(7)))
}

export function isIcon(value) {
  return value === null || (isText(value) && (/^[\w-]+$/.test(value) || isWebUrl(value)))
}

export function isDate(value) {
  if (!isText(value) || !/^[1-9]\d{3}-\d{2}-\d{2}$/.test(value)) {
    return false
  }

  const date = new Date(`${value}T00:00:00.000Z`)
  return !Number.isNaN(date.getTime()) && date.toISOString().slice(0, 10) === value
}

export function matchesFields(value, fields) {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
    && Object.entries(fields).every(([key, validate]) => validate(value[key]))
}

export function assertResponse(valid) {
  if (!valid) {
    throw new Error('接口数据格式异常，请稍后重试或联系站点管理员。')
  }
}

/** 发送公开请求并解析 Result，保留 HTTP 错误、业务错误和限流提示。 */
export async function request(path, options = {}) {
  let response
  try {
    response = await http.request({ url: path, ...options })
  } catch (error) {
    if (axios.isCancel(error) || error?.code === 'ERR_CANCELED') {
      throw new DOMException(error.message, 'AbortError')
    }
    throw reportRequestFailure(new Error('暂时无法连接服务器，请检查网络后重试。'), path)
  }

  // 先处理限流，即使响应体不是 JSON 也能提示等待时间。
  const { status, data: result } = response
  if (status === 429) {
    const seconds = response.headers.get('Retry-After')
    const wait = /^\d+$/.test(seconds || '') ? `请等待 ${seconds} 秒后重试。` : '请稍后重试。'
    const error = Object.assign(new Error(`访问过于频繁，${wait}`), {
      status: 429, code: 'RATE_LIMITED', retryAfter: Number(seconds) || 60,
    })
    throw reportRequestFailure(error, path)
  }

  const ok = status >= 200 && status < 300
  if (!result || typeof result !== 'object' || Object.getPrototypeOf(result) !== Object.prototype
    || Object.keys(result).length === 0) {
    const error = new Error(`服务器返回异常（HTTP ${status}），请稍后重试。`)
    throw ok || status >= 500 ? reportRequestFailure(error, path) : error
  }

  if (!ok || result.code !== 'OK') {
    const message = isText(result.msg) ? result.msg : `请求失败（HTTP ${status}）。`
    const error = Object.assign(new Error(message), { status, code: result.code })
    throw status >= 500 || result.code === 'ACCESS_BLOCKED' ? reportRequestFailure(error, path) : error
  }
  assertResponse(Object.hasOwn(result, 'data'))
  return result.data
}
