import axios from 'axios'

/** HTTP 请求和在线连接共用同一个接口根路径。 */
export const apiRoot = `${(import.meta.env?.VITE_API_ORIGIN || '').replace(/\/$/, '')}/api/v1`

let onFailure = () => {}

/**
 * 注册异常页处理函数，卸载时省略参数即可清除。
 * @param {(error: Error) => void} [handler] 页面错误处理函数
 * @returns {void}
 */
export function setRequestFailureHandler(handler = () => {}) {
  onFailure = handler
}

/**
 * 通知异常页，普通统计失败跳过通知，访问被封禁时仍通知。
 * @param {Error & {code?: string}} error 请求错误
 * @param {string} path 相对接口路径
 * @returns {Error} 供调用方继续抛出的原错误
 */
export function reportRequestFailure(error, path) {
  const route = path.split('?')[0]
  if (
    error.code === 'ACCESS_BLOCKED' ||
    !/^\/cv\/analytics\/(page-views|online\/tickets)$/.test(route)
  ) {
    onFailure(error)
  }
  return error
}

/** 匿名访问公开接口，使用 fetch 适配器确保同源和跨域均不带 Cookie，保留 HTTP 错误响应供下方统一处理。 */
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
 * 检查字段是否为非负十进制整数字符串。
 * @param {unknown} value 待校验的值
 * @returns {boolean} 是否为合法计数字符串
 */
export const isCount = (value) => typeof value === 'string' && /^(0|[1-9]\d*)$/.test(value)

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
 * 响应格式不符时抛出统一异常，阻止错误数据进入页面。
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
  assertResponse(Array.isArray(result.errors) && Object.hasOwn(result, 'data'))
  return result.data
}

/**
 * 逐页读取全部公开简历记录，按服务端顺序合并返回。
 * @param {string} path 相对接口路径
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object[]>} 合并后的记录列表
 */
export async function getAllPages(path, signal) {
  const records = []
  let page = 1
  const pageSize = 100

  while (true) {
    const data = await request(path, signal, { params: { page, pageSize } })
    assertResponse(data && Array.isArray(data.records) && isCount(data.totalPages))
    records.push(...data.records)
    if (BigInt(page) >= BigInt(data.totalPages) || data.records.length === 0) {
      return records
    }
    page += 1
  }
}
