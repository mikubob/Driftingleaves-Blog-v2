import axios from 'axios'
import { reportRequestFailure } from './requestFailure.mjs'

export const apiRoot = `${(import.meta.env?.VITE_API_ORIGIN || '').replace(/\/$/, '')}/api/v1`

/** 匿名访问公开接口，使用 fetch 适配器确保同源和跨域均不带 Cookie，保留 HTTP 错误响应供下方统一处理。 */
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
 * @returns {boolean} 是否符合格式
 */
export const isText = (value) => typeof value === 'string'
/**
 * 检查字段是否为字符串或 null。
 * @param {unknown} value 待校验的字段值
 * @returns {boolean} 是否符合格式
 */
export const isNullableText = (value) => value === null || isText(value)
/**
 * 检查字段是否为网页地址或 null。
 * @param {unknown} value 待校验的字段值
 * @returns {boolean} 是否符合格式
 */
export const isNullableWebUrl = (value) => value === null || isWebUrl(value)
/**
 * 检查字段是否为有符号 64 位范围内的正整数字符串。
 * @param {unknown} value 待校验的字段值
 * @returns {boolean} 是否符合格式
 */
export const isId = (value) =>
  isText(value) && /^[1-9]\d*$/.test(value) && BigInt(value) <= 9223372036854775807n
/**
 * 检查字段是否为非负十进制整数字符串。
 * @param {unknown} value 待校验的字段值
 * @returns {boolean} 是否符合格式
 */
export const isCount = (value) => isText(value) && /^(0|[1-9]\d*)$/.test(value)

/**
 * 检查字段是否为不含用户名和密码的 HTTP(S) 地址。
 * @param {unknown} value 待校验的字段值
 * @returns {boolean} 是否符合格式
 */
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

/**
 * 检查字段是否为有效邮箱地址。
 * @param {unknown} value 待校验的字段值
 * @returns {boolean} 是否符合格式
 */
export function isEmail(value) {
  return (
    isText(value) &&
    /^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?(?:\.[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?)+$/.test(
      value
    )
  )
}

/**
 * 检查字段是否为网页地址或不含查询参数和片段的邮件链接。
 * @param {unknown} value 待校验的字段值
 * @returns {boolean} 是否符合格式
 */
export function isSocialUrl(value) {
  return (
    isWebUrl(value) ||
    (isText(value) && value.startsWith('mailto:') && !/[?#]/.test(value) && isEmail(value.slice(7)))
  )
}

/**
 * 检查字段是否为本地图标键、网页地址或 null。
 * @param {unknown} value 待校验的字段值
 * @returns {boolean} 是否符合格式
 */
export function isIcon(value) {
  return value === null || (isText(value) && (/^[\w-]+$/.test(value) || isWebUrl(value)))
}

/**
 * 检查字段是否为真实存在的 YYYY-MM-DD 日期。
 * @param {unknown} value 待校验的字段值
 * @returns {boolean} 是否符合格式
 */
export function isDate(value) {
  if (!isText(value) || !/^[1-9]\d{3}-\d{2}-\d{2}$/.test(value)) {
    return false
  }

  const date = new Date(`${value}T00:00:00.000Z`)
  return !Number.isNaN(date.getTime()) && date.toISOString().slice(0, 10) === value
}

/**
 * 逐项校验响应对象的指定字段。
 * @param {unknown} value 待校验的响应对象
 * @param {Record<string, (value: unknown) => boolean>} fields 各字段的校验函数
 * @returns {boolean} 所有指定字段是否通过校验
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
 * 响应格式不符时抛出异常，阻止错误数据进入页面。
 * @param {boolean} valid 格式校验结果
 * @returns {void}
 */
export function assertResponse(valid) {
  if (!valid) {
    throw new Error('接口数据格式异常，请稍后重试或联系站点管理员。')
  }
}

/**
 * 发送匿名请求并解析业务响应，失败时抛出错误。
 * @param {string} path 相对接口路径
 * @param {AbortSignal} [signal] 请求取消信号
 * @param {import('axios').AxiosRequestConfig} [options] 请求方法、参数和请求体
 * @returns {Promise<unknown>} 成功响应的 data 字段
 */
export async function request(path, signal, options = {}) {
  // 1. 区分主动取消和网络故障，卸载时取消请求无需显示异常页。
  let response
  try {
    response = await http.request({ url: path, signal, ...options })
  } catch (error) {
    if (axios.isCancel(error) || error?.code === 'ERR_CANCELED') {
      throw new DOMException('请求已取消。', 'AbortError')
    }
    throw reportRequestFailure(new Error('暂时无法连接服务器，请检查网络后重试。'), path)
  }

  // 2. 优先读取限流响应头，即使响应体为空也能提示等待时间。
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

  // 3. 先检查响应结构，再结合 HTTP 状态和业务码决定是否通知异常页。
  const ok = status >= 200 && status < 300
  if (
    !result ||
    Object.getPrototypeOf(result) !== Object.prototype ||
    Object.keys(result).length === 0
  ) {
    const error = new Error(`服务器返回异常（HTTP ${status}），请稍后重试。`)
    throw ok || status >= 500 ? reportRequestFailure(error, path) : error
  }

  if (!ok || result.code !== 'OK') {
    const message = isText(result.msg) ? result.msg : `请求失败（HTTP ${status}）。`
    const error = Object.assign(new Error(message), { status, code: result.code })
    throw status >= 500 || result.code === 'ACCESS_BLOCKED'
      ? reportRequestFailure(error, path)
      : error
  }
  assertResponse(Object.hasOwn(result, 'data'))
  return result.data
}

/**
 * 逐页校验并合并简历记录，供展示和打印使用。
 * @param {string} path 相对接口路径
 * @param {Record<string, (value: unknown) => boolean>} fields 各字段的校验函数
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object[]>} 按页码顺序合并的记录
 */
export async function getAllPages(path, fields, signal) {
  const records = []
  let page = 1

  // 1. 按接口上限逐页请求，校验页码和每条记录后再合并。
  while (page <= 100000) {
    const data = await request(path, signal, { params: { page, pageSize: 100 } })
    assertResponse(
      matchesFields(data, {
        page: (value) => value === page,
        pageSize: (value) => value === 100,
        total: isCount,
        totalPages: isCount,
        records: (value) =>
          Array.isArray(value) && value.every((item) => matchesFields(item, fields))
      })
    )
    records.push(...data.records)
    // 2. 用整数精确比较总页数，避免把后端的计数字符串转为浮点数。
    if (BigInt(page) >= BigInt(data.totalPages)) {
      return records
    }
    page += 1
  }

  throw new Error('简历内容超过接口分页范围，请联系站点管理员。')
}
