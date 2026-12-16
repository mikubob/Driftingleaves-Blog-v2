import axios from 'axios'
import { reportRequestFailure } from '../shared/requestFailure.mjs'

export const apiRoot = `${(import.meta.env?.VITE_API_ORIGIN || '').replace(/\/$/, '')}/api/v1`

/** 匿名访问公开接口，使用 fetch 适配器确保同源和跨域均不带 Cookie，保留 HTTP 错误响应供下方统一处理。 */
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
export const isId = (value) => isText(value) && /^[1-9]\d*$/.test(value)
  && BigInt(value) <= 9223372036854775807n
export const isCount = (value) => isText(value) && /^(0|[1-9]\d*)$/.test(value)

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

/** 按字段逐项校验响应对象。 */
export function matchesFields(value, fields) {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
    && Object.entries(fields).every(([key, validate]) => validate(value[key]))
}

/** 响应格式不符时中止处理，避免展示错误数据。 */
export function assertResponse(valid) {
  if (!valid) {
    throw new Error('接口数据格式异常，请稍后重试或联系站点管理员。')
  }
}

/** 发送公开请求并解析 Result，失败时抛出错误，不返回空数据充当成功。 */
export async function request(path, signal, options = {}) {
  let response
  try {
    response = await http.request({ url: path, signal, ...options })
  } catch (error) {
    if (axios.isCancel(error) || error?.code === 'ERR_CANCELED') {
      throw new DOMException('请求已取消。', 'AbortError')
    }
    throw reportRequestFailure(new Error('暂时无法连接服务器，请检查网络后重试。'), path)
  }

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
  if (!result || Object.getPrototypeOf(result) !== Object.prototype || Object.keys(result).length === 0) {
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

/** 逐页校验并合并全部简历记录。 */
export async function getAllPages(path, fields, signal) {
  const records = []
  let page = 1

  // 打印完整简历需要读取全部分页；ID 和分页总数始终保留字符串精度。
  while (page <= 100000) {
    const data = await request(path, signal, { params: { page, pageSize: 100 } })
    assertResponse(matchesFields(data, {
      page: (value) => value === page,
      pageSize: (value) => value === 100,
      total: isCount,
      totalPages: isCount,
      records: (value) => Array.isArray(value) && value.every((item) => matchesFields(item, fields)),
    }))
    records.push(...data.records)
    if (BigInt(page) >= BigInt(data.totalPages)) {
      return records
    }
    page += 1
  }

  throw new Error('简历内容超过接口分页范围，请联系站点管理员。')
}
