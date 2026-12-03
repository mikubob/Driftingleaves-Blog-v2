import { reportRequestFailure } from './shared/requestFailure.mjs'
import { isCaptchaId, setCaptchaHeaders, validateCaptcha } from './shared/captcha.mjs'

export const apiRoot = '/api/v1'
let sessionVersion = 0
let sessionUserId = () => null
let onExpired = () => {}
let onAccountChanged = () => {}

/** 从当前页面状态读取预期账号，并处理服务端会话变化。 */
export function bindSessionState(readUserId, expired, accountChanged) {
  sessionUserId = readUserId
  onExpired = expired
  onAccountChanged = accountChanged
}

/** 标记登录状态已变化，之前发出的请求不能清理新登录状态。 */
export function invalidateSessionRequests() {
  sessionVersion += 1
}

/** 保存后台请求失败的状态码、业务错误码和字段错误。 */
export class ApiError extends Error {
  constructor(message, status, code, errors = []) {
    super(message)
    this.status = status
    this.code = code
    this.errors = errors
  }
}

/** 校验业务 ID，接受 Long 范围内的正十进制字符串。 */
export function isId(value) {
  return (
    typeof value === 'string' &&
    /^[1-9]\d{0,18}$/.test(value) &&
    BigInt(value) <= 9223372036854775807n
  )
}

/** 检查接口返回的id和计数，避免把 BIGINT 转成浮点数后丢失精度。 */
function validateNumbers(value, key = '') {
  if (key === 'captchaId' && isCaptchaId(value)) {
    return
  }
  if (value === null) {
    return
  }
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
  if (value && typeof value === 'object') {
    for (const [field, item] of Object.entries(value)) {
      validateNumbers(item, field)
    }
  }
}

/** 发送上传表单，按浏览器报告的请求体字节数更新进度。 */
function sendUpload(url, { method, headers, body, signal, onUploadProgress }) {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) {
      reject(signal.reason)
      return
    }

    const xhr = new XMLHttpRequest()
    xhr.upload.addEventListener('progress', ({ lengthComputable, loaded, total }) => {
      if (lengthComputable && total > 0) {
        onUploadProgress(Math.floor(loaded / total * 100))
      }
    })
    xhr.open(method, url)
    for (const [name, value] of headers) {
      xhr.setRequestHeader(name, value)
    }
    xhr.addEventListener('load', () => {
      resolve({
        status: xhr.status,
        ok: xhr.status >= 200 && xhr.status < 300,
        headers: { get: (name) => xhr.getResponseHeader(name) },
        json: () => JSON.parse(xhr.responseText),
      })
    })
    xhr.addEventListener('error', () => reject(new TypeError('上传请求连接失败。')))
    xhr.addEventListener('abort', () => reject(signal?.reason ?? new DOMException('上传已取消。', 'AbortError')))
    const abort = () => xhr.abort()
    xhr.addEventListener('loadend', () => signal?.removeEventListener('abort', abort))
    xhr.send(body)
    signal?.addEventListener('abort', abort, { once: true })
  })
}

/** 发送后台请求，统一处理登录状态、Result 响应、版本和限流提示；失败后不自动重试。 */
export async function request(path, {
  body, revision, captcha, expectedUserId = sessionUserId(), blob = false, rateLimitInForm = false,
  fatalFailure = false, onUploadProgress, ...options
} = {}) {
  const headers = new Headers({ Accept: blob ? '*/*' : 'application/json' })
  setCaptchaHeaders(headers, captcha)
  if (expectedUserId) {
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

  const requestSessionVersion = sessionVersion
  const url = `${apiRoot}${path}`
  let response
  try {
    if (multipart && onUploadProgress) {
      response = await sendUpload(url, { ...options, headers, body, onUploadProgress })
    } else {
      response = await fetch(url, {
        ...options,
        headers,
        body: body === undefined || multipart ? body : JSON.stringify(body),
        cache: 'no-store',
        credentials: 'same-origin',
      })
    }
  } catch (error) {
    if (error.name === 'AbortError') {
      throw error
    }
    throw reportRequestFailure(new Error('无法连接服务器，请检查网络后重试。'), path, { fatal: fatalFailure })
  }
  if (response.status === 429) {
    const seconds = response.headers.get('Retry-After')
    const message = /^\d+$/.test(seconds || '')
      ? `请求过于频繁，请等待 ${seconds} 秒后重试。`
      : '请求过于频繁，请稍后重试。'
    const error = new ApiError(message, 429, 'RATE_LIMITED')
    error.retryAfter = Number(seconds) || 60
    throw rateLimitInForm ? error : reportRequestFailure(error, path, { fatal: fatalFailure })
  }
  if (blob && response.ok) {
    const file = await response.blob()
    if (!['image/png', 'image/jpeg', 'image/webp', 'audio/mpeg', 'audio/wav', 'audio/ogg', 'audio/flac',
      'text/plain', 'application/json'].includes(file.type.split(';')[0])) {
      throw new Error('暂时无法读取此文件，请重新选择文件后重试。')
    }
    return { data: file }
  }
  let result
  try {
    result = await response.json()
  } catch (failure) {
    if (failure.name === 'AbortError') {
      throw failure
    }
    const error = new Error(`服务器返回异常（HTTP ${response.status}）。`)
    throw response.ok || response.status >= 500
      ? reportRequestFailure(error, path, { fatal: fatalFailure })
      : error
  }
  if (!response.ok || result?.code !== 'OK') {
    let message =
      typeof result?.msg === 'string' ? result.msg : `请求失败（HTTP ${response.status}）。`
    const errors = Array.isArray(result?.errors)
      ? result.errors.filter(
          (item) => typeof item?.field === 'string' && typeof item.message === 'string',
        )
      : []
    if (response.status === 401 && result?.code === 'UNAUTHENTICATED'
      && requestSessionVersion === sessionVersion) {
      onExpired()
    }
    if (response.status === 409 && result?.code === 'SESSION_ACCOUNT_CHANGED'
      && requestSessionVersion === sessionVersion) {
      onAccountChanged()
    }
    if (response.status === 412) {
      message = '内容已被其他人修改。请保留当前输入，重新获取详情后合并修改。'
    }
    if (response.status === 428) {
      message = '缺少编辑版本，请重新加载详情后操作。'
    }
    const error = new ApiError(message, response.status, result?.code, errors)
    throw response.status >= 500 || result?.code === 'ACCESS_BLOCKED'
      ? reportRequestFailure(error, path, { fatal: fatalFailure })
      : error
  }
  if (!Object.hasOwn(result, 'data') || !Array.isArray(result.errors)) {
    throw new Error('服务器返回的数据异常，请刷新页面后重试；仍失败时请联系站点管理员。')
  }
  if (path === '/admin/auth/captcha') {
    validateCaptcha(result.data)
  }
  validateNumbers(result.data)
  return { data: result.data, revision: response.headers.get('X-Revision') }
}

/** 只发送非空筛选条件，保留数字 0 和字符串 ID。 */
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

/** 查询后台分页并校验响应，记录总数和总页数保留字符串。 */
export async function getPage(path, params, signal) {
  const { data } = await request(`${path}${queryString(params)}`, { signal })
  if (
    !data ||
    !Array.isArray(data.records) ||
    !Number.isInteger(data.page) ||
    !Number.isInteger(data.pageSize) ||
    !/^\d+$/.test(data.total) ||
    typeof data.total !== 'string' ||
    typeof data.totalPages !== 'string' ||
    !/^\d+$/.test(data.totalPages)
  ) {
    throw new Error('列表数据加载异常，请刷新列表后重试。')
  }
  return data
}

/** 查询选择器的全部选项，读取所有分页，避免漏掉后续页。 */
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

/** 私密文件只从本站已知的后台 API 路径读取。 */
export async function getFile(path, signal) {
  const prefix = '/api/v1'
  if (
    !/^\/api\/v1\/admin\/(?:files\/[1-9]\d*|articles\/[1-9]\d*\/files\/[1-9]\d*)\/content$/.test(
      path,
    )
  ) {
    throw new Error('文件地址无效，请从文件列表重新选择。')
  }
  const { data } = await request(path.slice(prefix.length), { blob: true, signal })
  return data
}

/** 正文图片仍只允许图片 Blob，调用方负责释放临时地址。 */
export async function getImage(path, signal) {
  const data = await getFile(path, signal)
  if (!['image/png', 'image/jpeg', 'image/webp'].includes(data.type)) {
    throw new Error('文件响应不是可预览的 PNG/JPEG/WebP 图片。')
  }
  return URL.createObjectURL(data)
}
