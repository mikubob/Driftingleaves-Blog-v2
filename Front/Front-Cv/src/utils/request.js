/**
 * 简历端网络请求与安全校验模块 - 封装匿名 HTTP 请求、分页拉取及链接/响应校验工具
 * 统一处理取消信号、429 限流提示、服务端故障上报与公开接口数据格式断言。
 */
import axios from 'axios'

/**
 * 统一 API 根路径
 * HTTP 请求和在线 WebSocket 连接共用同一接口根地址。
 */
export const apiRoot = `${(import.meta.env?.VITE_API_ORIGIN || '').replace(/\/$/, '')}/api/v1`

/** 全局全屏错误页回调函数，默认为空实现。 */
let onFailure = () => {}

/**
 * 注册异常页处理函数，卸载时省略参数即可清除
 *
 * @param {(error: Error) => void} [handler] 页面错误处理函数
 * @returns {void}
 */
export function setRequestFailureHandler(handler = () => {}) {
  onFailure = handler
}

/**
 * 通知异常页，普通统计失败跳过通知，访问被封禁时仍通知
 *
 * 区分普通浏览/取票统计异常与全局严重故障，避免统计接口抖动阻断简历浏览。
 *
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

/**
 * 公开接口专用的 Axios 实例
 * 使用 fetch 适配器确保同源与跨域均不携带 Cookie，并放行所有 HTTP 状态码交由下方统一解析。
 */
export const http = axios.create({
  baseURL: apiRoot,
  adapter: 'fetch',
  timeout: 15000,
  withCredentials: false,
  headers: { Accept: 'application/json' },
  validateStatus: () => true
})

/**
 * 判断值是否为非空字符串
 *
 * @param {unknown} value 待检查的值
 * @returns {boolean} 去除首尾空白后长度大于 0 时返回 true
 */
const hasText = (value) => typeof value === 'string' && value.trim().length > 0

/**
 * 检查字段是否为非负十进制整数字符串
 *
 * @param {unknown} value 待校验的值
 * @returns {boolean} 是否为合法计数字符串
 */
export const isCount = (value) => typeof value === 'string' && /^(0|[1-9]\d*)$/.test(value)

/**
 * 检查字段是否为不含用户名和密码的 HTTP(S) 地址
 *
 * 拦截控制字符、空白符、反斜杠及携带凭据的链接，避免前端渲染不安全外链。
 *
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
 * 检查字段是否为安全的网页地址或无注入参数的 mailto 链接
 *
 * 先放行合法的 HTTP(S) 地址；若是 mailto 协议，则校验不存在查询参数、片段或编码注入字符。
 *
 * @param {unknown} value 待校验的社交链接
 * @returns {boolean} 是否允许跳转
 */
export function isSafeSocialUrl(value) {
  // 1. 合法网页地址直接放行
  if (isSafeUrl(value)) {
    return true
  }
  // 2. 非网页地址仅允许无查询参数和锚点的 mailto 协议
  if (typeof value !== 'string' || !value.startsWith('mailto:') || /[?#]/.test(value)) {
    return false
  }
  // 3. 解码邮箱地址并拦截控制字符、逗号、空白及非法邮箱格式
  try {
    const address = decodeURIComponent(value.slice(7))
    return !/[?#\p{Cc}\s,]/u.test(address) && /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(address)
  } catch {
    return false
  }
}

/**
 * 响应格式不符时抛出统一异常，阻止错误数据进入页面
 *
 * @param {boolean} valid 格式校验结果
 * @returns {void}
 */
export function assertResponse(valid) {
  if (!valid) {
    throw new Error('接口数据格式异常，请稍后重试或联系站点管理员。')
  }
}

/**
 * 发送匿名请求并解析业务响应，失败时抛出错误
 *
 * 统一完成取消异常归一化、429 限流解析、响应对象结构校验及异常页上报判定。
 *
 * @param {string} path 相对接口路径
 * @param {AbortSignal} [signal] 请求取消信号
 * @param {import('axios').AxiosRequestConfig} [options] 请求方法、参数和请求体
 * @returns {Promise<unknown>} 成功响应的 data 字段
 */
export async function request(path, signal, options = {}) {
  // 1. 区分主动取消和网络故障，卸载时取消请求无需显示异常页
  let response
  try {
    response = await http.request({ url: path, signal, ...options })
  } catch (error) {
    if (axios.isCancel(error) || error?.code === 'ERR_CANCELED') {
      throw new DOMException('请求已取消。', 'AbortError')
    }
    throw reportRequestFailure(new Error('暂时无法连接服务器，请检查网络后重试。'), path)
  }

  // 2. 优先读取限流响应头，即使响应体为空也能提示等待时间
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

  // 3. 先检查响应结构，再结合 HTTP 状态和业务码决定是否通知异常页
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
  // 4. 确认成功响应包含统一的 errors 与 data 封装字段
  assertResponse(Array.isArray(result.errors) && Object.hasOwn(result, 'data'))
  return result.data
}

/**
 * 逐页读取全部公开简历记录，按服务端顺序合并返回
 *
 * 使用 BigInt 比较当前页与服务端返回的总页数字符串，避免超大页码精度问题。
 *
 * @param {string} path 相对接口路径
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object[]>} 合并后的记录列表
 */
export async function getAllPages(path, signal) {
  const records = []
  let page = 1
  const pageSize = 100

  while (true) {
    // 1. 拉取当前分页并校验分页元数据与记录数组结构
    const data = await request(path, signal, { params: { page, pageSize } })
    assertResponse(data && Array.isArray(data.records) && isCount(data.totalPages))
    records.push(...data.records)
    // 2. 已达最后一页或本页无数据时结束循环并返回合并结果
    if (BigInt(page) >= BigInt(data.totalPages) || data.records.length === 0) {
      return records
    }
    page += 1
  }
}
