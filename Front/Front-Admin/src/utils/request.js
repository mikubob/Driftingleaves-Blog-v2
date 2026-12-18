import axios, { AxiosHeaders } from 'axios'
import { reportRequestFailure } from './requestFailure.mjs'
import { isCaptchaId, setCaptchaHeaders, validateCaptcha } from './captcha.mjs'

export const apiRoot = '/api/v1'
export const http = axios.create({
  baseURL: apiRoot,
  timeout: 300000,
  withCredentials: true,
  headers: { Accept: 'application/json' },
})

let sessionVersion = 0
let sessionUserId = () => null
let onExpired = () => {}
let onAccountChanged = () => {}

/**
 * 从当前页面状态读取预期账号，并处理服务端会话变化。
 * @param {Function} readUserId 读取当前账号ID
 * @param {Function} expired 登录失效回调
 * @param {Function} accountChanged 账号变化回调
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

/** 保存后台请求失败的状态码、业务错误码和字段错误。 */
class ApiError extends Error {
  /**
   * 记录请求失败的状态和字段错误。
   * @param {string} message 错误提示
   * @param {number} status HTTP状态码
   * @param {string} code 业务错误码
   * @param {Object[]} [errors] 字段错误
   */
  constructor(message, status, code, errors = []) {
    super(message)
    this.status = status
    this.code = code
    this.errors = errors
  }
}

/**
 * 校验业务 ID，接受 Long 范围内的正十进制字符串。
 * @param {unknown} value 待检查的值
 * @returns {boolean} 是否为有效业务ID
 */
export function isId(value) {
  return (
    typeof value === 'string' &&
    /^[1-9]\d{0,18}$/.test(value) &&
    BigInt(value) <= 9223372036854775807n
  )
}

/**
 * 检查接口返回的id和计数，避免把 BIGINT 转成浮点数后丢失精度。
 * @param {unknown} value 待检查的值
 * @param {string} [key] 响应字段名
 * @returns {void}
 */
function validateNumbers(value, key = '') {
  // 1. 跳过独立格式的验证码标识和可空字段。
  if (key === 'captchaId' && isCaptchaId(value)) {
    return
  }
  if (value === null) {
    return
  }
  // 2. 逐项校验主键和十进制计数，避免精度丢失。
  if (key === 'id' || /(?:Id|Ids)$/.test(key)) {
    const values = Array.isArray(value) ? value : [value]
    if (!values.every(isId)) {
      throw new Error('服务器返回的记录信息异常，请刷新页面后重试；仍失败时请联系站点管理员。')
    }
  }
  if (
    (/(?:Count|Bytes)$/.test(key) || key === 'totalViews') &&
    (typeof value !== 'string' || !/^\d+$/.test(value))
  ) {
    throw new Error('服务器返回的统计数据异常，请刷新页面后重试。')
  }
  // 3. 继续检查嵌套对象和数组中的字段。
  if (value && typeof value === 'object') {
    for (const [field, item] of Object.entries(value)) {
      validateNumbers(item, field)
    }
  }
}

/**
 * 发送后台请求，统一处理登录状态、Result 响应、版本和限流提示；失败后不自动重试。
 * @param {string} path 请求路径
 * @param {Object} [options] 请求体、版本、验证码及传输选项
 * @returns {Promise<Object>} 响应数据及可用的编辑版本
 */
export async function request(path, {
  body, revision, captcha, expectedUserId = sessionUserId(), blob = false, rateLimitInForm = false,
  fatalFailure = false, onUploadProgress, ...options
} = {}) {
  // 1. 校验验证码和编辑版本，带上发起请求时的账号。
  const headers = new AxiosHeaders({ 'Cache-Control': 'no-cache' })
  if (blob) {
    headers.set('Accept', '*/*')
  }
  setCaptchaHeaders(headers, captcha)
  const writing = options.method && !['GET', 'HEAD'].includes(options.method.toUpperCase())
  const requiresAccount =
    !path.startsWith('/admin/auth/') || path === '/admin/auth/logout' || body?.operation === 'BIND'
  if ((writing && requiresAccount) || expectedUserId != null) {
    if (!isId(expectedUserId)) {
      throw new Error('未取得当前账号，请重新登录并确认操作。')
    }
    headers.set('X-Expected-User-Id', expectedUserId)
  }
  if (revision !== undefined) {
    if (typeof revision !== 'string' || !/^"[^"\r\n]+"$/.test(revision)) {
      throw new Error('未取得有效编辑版本，请重新加载详情。')
    }
    headers.set('If-Revision', revision)
  }
  const multipart = body instanceof FormData
  if (body !== undefined && !multipart) {
    headers.set('Content-Type', 'application/json')
  }

  // 2. 让浏览器生成上传表单的分隔符，未知总字节数时保留未定进度。
  const config = {
    ...options,
    headers,
    data: body,
    responseType: blob ? 'blob' : 'json',
    validateStatus: () => true,
  }
  if (onUploadProgress) {
    config.onUploadProgress = ({ loaded, total }) => {
      if (total > 0) {
        onUploadProgress(Math.min(100, Math.floor((loaded / total) * 100)))
      }
    }
  }

  const requestSessionVersion = sessionVersion
  let response
  try {
    response = await http.request(path, config)
  } catch (error) {
    if (axios.isCancel(error) || error?.code === 'ERR_CANCELED') {
      const reason = options.signal?.reason
      throw reason?.name === 'AbortError' ? reason : new DOMException('请求已取消。', 'AbortError')
    }
    if (error.name === 'AbortError') {
      throw error
    }
    throw reportRequestFailure(new Error('无法连接服务器，请检查网络后重试。'), { fatal: fatalFailure })
  }

  // 3. 先处理限流和下载成功，再按业务响应检查错误。
  const ok = response.status >= 200 && response.status < 300
  // 换号后即使旧请求成功，也不能继续更新页面或触发下一步写入。
  if (ok && requestSessionVersion !== sessionVersion) {
    throw new ApiError('登录账号已变化，请重新确认操作。', 409, 'SESSION_ACCOUNT_CHANGED')
  }
  if (response.status === 429) {
    const seconds = response.headers.get('Retry-After')
    const message = /^\d+$/.test(seconds || '')
      ? `请求过于频繁，请等待 ${seconds} 秒后重试。`
      : '请求过于频繁，请稍后重试。'
    const error = new ApiError(message, 429, 'RATE_LIMITED')
    error.retryAfter = Number(seconds) || 60
    throw rateLimitInForm ? error : reportRequestFailure(error, { fatal: fatalFailure })
  }
  if (blob && ok) {
    const file = response.data
    if (!['image/png', 'image/jpeg', 'image/webp', 'audio/mpeg', 'audio/wav', 'audio/ogg', 'audio/flac',
      'audio/mp4', 'audio/aac', 'text/plain', 'application/json'].includes(file.type.split(';')[0])) {
      throw new Error('暂时无法读取此文件，请重新选择文件后重试。')
    }
    return { data: file }
  }
  let result = response.data
  if (result instanceof Blob) {
    // 下载失败时，服务端的 JSON 错误也会被浏览器包装成 Blob。
    const text = await result.text()
    try {
      result = JSON.parse(text)
    } catch {
      result = null
    }
  }
  if (!result || Object.getPrototypeOf(result) !== Object.prototype || !Object.keys(result).length) {
    const error = new Error(`服务器返回异常（HTTP ${response.status}）。`)
    throw ok || response.status >= 500
      ? reportRequestFailure(error, { fatal: fatalFailure })
      : error
  }
  // 4. 仅让同一会话的失败响应清理登录状态，版本冲突交给用户处理。
  if (!ok || result.code !== 'OK') {
    let message =
      typeof result.msg === 'string' && result.msg.trim() ? result.msg : `请求失败（HTTP ${response.status}）。`
    const errors = Array.isArray(result.errors)
      ? result.errors.filter(
          (item) => typeof item?.field === 'string' && typeof item.message === 'string',
        )
      : []
    if (response.status === 401 && result.code === 'UNAUTHENTICATED'
      && requestSessionVersion === sessionVersion) {
      onExpired()
    }
    if (response.status === 409 && result.code === 'SESSION_ACCOUNT_CHANGED') {
      message = '登录账号已变化，请重新确认操作。'
      if (requestSessionVersion === sessionVersion) {
        onAccountChanged()
      }
    }
    if (response.status === 412) {
      message = '内容已被其他人修改。请保留当前输入，重新获取详情后合并修改。'
    }
    if (response.status === 428) {
      message = '缺少编辑版本，请重新加载详情后操作。'
    }
    const error = new ApiError(message, response.status, result.code, errors)
    throw response.status >= 500 || result.code === 'ACCESS_BLOCKED'
      ? reportRequestFailure(error, { fatal: fatalFailure })
      : error
  }
  // 5. 校验成功响应的字段和计数，再把原始版本交给编辑页。
  if (!Object.hasOwn(result, 'data') || !Array.isArray(result.errors)) {
    throw new Error('服务器返回的数据异常，请刷新页面后重试；仍失败时请联系站点管理员。')
  }
  if (
    expectedUserId &&
    (path === '/admin/me' || path === '/admin/me/profile') &&
    result.data?.userId !== expectedUserId
  ) {
    onAccountChanged()
    throw new ApiError('登录账号已变化，请重新确认操作。', 409, 'SESSION_ACCOUNT_CHANGED')
  }
  if (path === '/admin/auth/captcha') {
    validateCaptcha(result.data)
  }
  validateNumbers(result.data)
  return { data: result.data, revision: response.headers.get('X-Revision') ?? null }
}

/**
 * 只发送非空筛选条件，保留数字 0 和字符串 ID。
 * @param {Object} params 查询参数
 * @returns {string} 带问号的查询串或空字符串
 */
export function queryString(params) {
  const query = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) {
    if (value !== '' && value !== null && value !== undefined) {
      if (['begin', 'end'].includes(key) && typeof value === 'string' && value.includes('T')) {
        query.set(key, new Date(value).toISOString())
      } else {
        query.set(key, String(value))
      }
    }
  }
  const search = query.toString()
  return search ? `?${search}` : ''
}

/**
 * 查询后台分页并校验响应，记录总数和总页数保留字符串。
 * @param {string} path 请求路径
 * @param {Object} params 查询参数
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 校验后的分页数据
 */
export async function getPage(path, params, signal) {
  const { data } = await request(`${path}${queryString(params)}`, { signal })
  if (
    !data ||
    !Array.isArray(data.records) ||
    !Number.isSafeInteger(data.page) ||
    data.page < 1 ||
    data.page > 100000 ||
    !Number.isSafeInteger(data.pageSize) ||
    data.pageSize < 1 ||
    data.pageSize > 100 ||
    !/^\d+$/.test(data.total) ||
    typeof data.total !== 'string' ||
    typeof data.totalPages !== 'string' ||
    !/^\d+$/.test(data.totalPages)
  ) {
    throw new Error('列表数据加载异常，请刷新列表后重试。')
  }
  return data
}

/**
 * 查询选择器的全部选项，读取所有分页，避免漏掉后续页。
 * @param {string} path 请求路径
 * @param {Object} [params] 查询参数
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object[]>} 全部分页记录
 */
export async function getOptions(path, params = {}, signal) {
  const records = []
  let page = 1
  while (true) {
    const data = await getPage(path, { ...params, page, pageSize: 100 }, signal)
    records.push(...data.records)
    if (BigInt(page) >= BigInt(data.totalPages)) {
      return records
    }
    page += 1
  }
}

/**
 * 私密文件只从本站已知的后台 API 路径读取。
 * @param {string} path 请求路径
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Blob>} 文件内容
 */
export async function getFile(path, signal) {
  if (
    !/^\/api\/v1\/admin\/(?:files\/[1-9]\d*|articles\/[1-9]\d*\/files\/[1-9]\d*)\/content$/.test(
      path,
    )
  ) {
    throw new Error('文件地址无效，请从文件列表重新选择。')
  }
  const { data } = await request(path.slice(apiRoot.length), { blob: true, signal })
  return data
}

/**
 * 正文图片仍只允许图片 Blob，调用方负责释放临时地址。
 * @param {string} path 请求路径
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<string>} 使用后需释放的图片地址
 */
export async function getImage(path, signal) {
  const data = await getFile(path, signal)
  if (!['image/png', 'image/jpeg', 'image/webp'].includes(data.type)) {
    throw new Error('文件响应不是可预览的 PNG/JPEG/WebP 图片。')
  }
  return URL.createObjectURL(data)
}

/** 下载已预览的外链图片或临时地址，禁止把后台账号和版本头带到外站。 */
export async function downloadImage(url, signal) {
  const { data } = await axios.get(url, { responseType: 'blob', signal })
  if (!data.type.startsWith('image/')) {
    throw new Error('下载结果不是图片。')
  }
  return data
}
