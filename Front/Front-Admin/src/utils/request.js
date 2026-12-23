/**
 * 请求封装工具模块 - 统一处理后台接口请求、会话防串号校验、响应结构检查、限流与异常拦截
 * 封装 Axios 客户端、图形验证码请求头、分页与全量选项读取、受保护文件/图片拉取以及 404 安全上报
 */
import axios, { AxiosHeaders } from 'axios'

/**
 * 后端 REST API 统一版本前缀
 */
export const apiRoot = '/api/v1'

/**
 * 管理端公共 Axios 客户端实例
 * 默认携带同源 Cookie 会话凭证，超时 5 分钟，接受 JSON 响应
 */
export const http = axios.create({
  baseURL: apiRoot,
  timeout: 300000,
  withCredentials: true,
  headers: { Accept: 'application/json' },
})

/** 已注册的全局致命请求异常回调 */
let onFailure = null
/** 应用根组件尚未挂载前捕获并暂存的首个致命异常 */
let pendingFailure = null

/**
 * 注册或注销全局致命请求异常处理函数
 * 若在根组件挂载之前已经触发过致命异常，注册完成时会立即补发给处理函数
 *
 * @param {Function|null} [handler=null] 全局异常处理函数，传空表示注销
 * @returns {void}
 */
export function setRequestFailureHandler(handler = null) {
  onFailure = typeof handler === 'function' ? handler : null
  if (onFailure && pendingFailure) {
    const error = pendingFailure
    pendingFailure = null
    onFailure(error)
  }
}

/**
 * 按错误严重级别决定是否上报至全局异常页
 * 仅站点封禁（ACCESS_BLOCKED）或显式标记为致命错误（如启动会话恢复失败）才切换全屏异常页；
 * 页内普通业务请求的 5xx、429 与网络抖动保留在当前页面局部提示，避免卸载编辑界面丢失草稿
 *
 * @param {Error} error 请求过程中捕获的异常对象
 * @param {Object} [options] 上报选项
 * @param {boolean} [options.fatal=false] 是否强制作为致命错误上报
 * @returns {Error} 原样返回异常对象以便调用方继续抛出
 */
export function reportRequestFailure(error, { fatal = false } = {}) {
  if (error?.code !== 'ACCESS_BLOCKED' && !fatal) {
    return error
  }
  if (onFailure) {
    onFailure(error)
  } else {
    pendingFailure = error
  }
  return error
}

/**
 * 校验图形验证码标识格式
 * 验证码标识独立于数据库业务 ID，固定为 43 位 URL 安全 Base64 字符
 *
 * @param {unknown} value 待检查的验证码标识
 * @returns {boolean} 是否符合 43 位安全字符格式
 */
export const isCaptchaId = (value) => typeof value === 'string' && /^[A-Za-z0-9_-]{43}$/.test(value)

/**
 * 校验后端图形验证码响应载荷的完整性与图片协议安全
 * 仅允许 120 秒有效期与内联 PNG Data URI，拒绝外链图片地址
 *
 * @param {unknown} value 验证码接口返回的 data 对象
 * @returns {void}
 */
export function validateCaptcha(value) {
  if (!value || !isCaptchaId(value.captchaId) || value.expiresIn !== 120
    || typeof value.imageBase64 !== 'string'
    || !/^data:image\/png;base64,[A-Za-z0-9+/]+={0,2}$/.test(value.imageBase64)) {
    throw new Error('验证码响应格式不正确，请重新获取。')
  }
}

/**
 * 校验并写入图形验证码请求头（X-Captcha-Id 与 X-Captcha-Code）
 * 验证码以字符串形式严格校验六位纯数字，保留前导零不丢失
 *
 * @param {AxiosHeaders} headers 当前请求头集合
 * @param {Object|undefined} captcha 图形验证码标识与用户输入值，未传入时跳过
 * @returns {void}
 */
export function setCaptchaHeaders(headers, captcha) {
  if (captcha === undefined) {
    return
  }
  if (!captcha || !isCaptchaId(captcha.captchaId) || typeof captcha.code !== 'string'
    || !/^[0-9]{6}$/.test(captcha.code)) {
    throw new Error('请获取验证码并填写图片中的六位数字。')
  }
  headers.set('X-Captcha-Id', captcha.captchaId)
  headers.set('X-Captcha-Code', captcha.code)
}

/**
 * 向后端安全审计接口上报单页应用未知 404 路由
 * 独立于业务请求层发送且不携带 Cookie，避免上报失败反过来触发错误页或重试循环
 *
 * @param {string} root 接口根路径（如 /api/v1）
 * @param {string} site 站点标识（管理端为 admin）
 * @returns {Promise<void>}
 */
export async function reportNotFound(root, site) {
  try {
    await axios.post(`${root}/${site}/security/not-found`, null, {
      adapter: 'fetch',
      withCredentials: false,
      timeout: 5000,
    })
  } catch {
    // 上报失败不影响当前错误页，也不再发送新请求。
  }
}

/** 会话代次版本号，用于识别并丢弃切号或注销前发出的过期在途请求 */
let sessionVersion = 0
/** 读取当前页面预期账号 ID 的回调 */
let sessionUserId = () => null
/** 当前会话收到 401 UNAUTHENTICATED 时的清理回调 */
let onExpired = () => {}
/** 当前会话收到 409 SESSION_ACCOUNT_CHANGED 或账号错配时的重置回调 */
let onAccountChanged = () => {}

/**
 * 绑定会话状态读取器与失效/切号回调到公共请求层
 * 由会话存储模块在初始化时注入，打破请求层与会话状态之间的循环依赖
 *
 * @param {() => string|null} readUserId 读取当前页面已就绪账号 ID 的函数
 * @param {() => void} expired 登录会话过期时的清理函数
 * @param {() => void} accountChanged 检测到登录账号变化时的重验函数
 * @returns {void}
 */
export function bindSessionState(readUserId, expired, accountChanged) {
  sessionUserId = readUserId
  onExpired = expired
  onAccountChanged = accountChanged
}

/**
 * 递增会话代次版本号，使此前发出的所有在途请求结果失效
 * 防止旧会话延迟返回的成功或 401/409 响应破坏新登录会话的状态
 *
 * @returns {void}
 */
export function invalidateSessionRequests() {
  sessionVersion += 1
}

/**
 * 后台业务请求错误类型
 * 封装 HTTP 状态码、后端业务错误码以及字段级校验错误列表，便于表单与全局错误处理统一识别
 */
class ApiError extends Error {
  /**
   * 创建带 HTTP 状态码、业务错误码与字段明细的请求异常实例
   *
   * @param {string} message 展示给用户的错误提示信息
   * @param {number} status HTTP 状态码
   * @param {string} code 后端返回的业务错误码（如 UNAUTHENTICATED、RATE_LIMITED 等）
   * @param {Object[]} [errors=[]] 字段级参数校验错误数组
   */
  constructor(message, status, code, errors = []) {
    super(message)
    this.status = status
    this.code = code
    this.errors = errors
  }
}

/**
 * 校验业务主键 ID 是否为 Java Long 正整数范围内的十进制字符串
 * 强制以字符串表示雪花/自增 BIGINT 主键，防止前端数字类型精度溢出
 *
 * @param {unknown} value 待检查的主键值
 * @returns {boolean} 是否为合法的正十进制 Long 字符串
 */
export function isId(value) {
  return (
    typeof value === 'string' &&
    /^[1-9]\d{0,18}$/.test(value) &&
    BigInt(value) <= 9223372036854775807n
  )
}

/**
 * 递归检查接口响应体中的所有 ID 字段格式
 * 确保服务端未将 BIGINT 主键序列化为 JS 浮点数导致精度丢失，同时放行 43 位验证码标识 captchaId
 *
 * @param {unknown} value 待检查的响应节点值
 * @param {string} [key=''] 当前节点对应的属性名
 * @returns {void}
 */
function validateIds(value, key = '') {
  if (value === null || value === undefined || (key === 'captchaId' && isCaptchaId(value))) {
    return
  }
  if (key === 'id' || /(?:Id|Ids)$/.test(key)) {
    const values = Array.isArray(value) ? value : [value]
    if (!values.every(isId)) {
      throw new Error('服务器返回的记录信息异常，请刷新页面后重试；仍失败时请联系站点管理员。')
    }
  }
  if (typeof value === 'object') {
    for (const [field, item] of Object.entries(value)) {
      validateIds(item, field)
    }
  }
}

/**
 * 管理端统一 HTTP 请求入口
 * 依次完成验证码与账号绑定头注入、上传进度换算、取消与网络异常归一化、限流与文件白名单校验、
 * 会话过期/切号联动以及 Result 响应体与 ID 精度检查；失败后绝不自动重试写入请求
 *
 * @param {string} path 相对于 /api/v1 的接口路径
 * @param {Object} [options={}] 请求配置项（包含 body、captcha、expectedUserId、blob、rateLimitInForm、fatalFailure、onUploadProgress 及 Axios 透传项）
 * @returns {Promise<{ data: any }>} 解包校验后的业务数据对象
 */
export async function request(path, {
  body, captcha, expectedUserId = sessionUserId(), blob = false, rateLimitInForm = false,
  fatalFailure = false, onUploadProgress, ...options
} = {}) {
  // 1. 组装请求头：禁用缓存、校验图形验证码、为受保护写操作强制附加预期账号头 X-Expected-User-Id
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
  const multipart = body instanceof FormData
  if (body !== undefined && !multipart) {
    headers.set('Content-Type', 'application/json')
  }

  // 2. 构建 Axios 请求配置（FormData 由浏览器自动生成 boundary，上传进度向下取整并封顶 100%）并发起请求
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

  // 3. 处理切号废弃响应、429 限流（提取 Retry-After）以及二进制文件下载的 MIME 白名单校验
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

  // 4. 处理非 OK 业务响应，仅当前会话代次触发登录失效或切号联动，封禁或 5xx 按策略上报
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
    const error = new ApiError(message, response.status, result.code, errors)
    throw response.status >= 500 || result.code === 'ACCESS_BLOCKED'
      ? reportRequestFailure(error, { fatal: fatalFailure })
      : error
  }

  // 5. 校验成功响应结构、当前账号一致性、图形验证码载荷与递归 ID 精度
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
  validateIds(result.data)
  return { data: result.data }
}

/**
 * 将筛选参数对象序列化为 URL 查询字符串
 * 自动跳过空字符串、null 与 undefined，保留数字 0 与字符串 ID，并将带时间部分的 begin/end 转为 UTC ISO 格式
 *
 * @param {Object} params 查询参数键值对对象
 * @returns {string} 以问号开头的查询字符串，无有效参数时返回空字符串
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
 * 请求后台分页列表并对分页结构做严格校验
 * 要求 records 为数组，且总记录数 total 与总页数 totalPages 均以非负整数字符串形式返回
 *
 * @param {string} path 分页列表接口路径
 * @param {Object} params 筛选条件与分页参数
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<{ records: Object[], total: string, totalPages: string }>} 校验通过的分页响应数据
 */
export async function getPage(path, params, signal) {
  // 1. 拼接查询参数并发起分页请求
  const { data } = await request(`${path}${queryString(params)}`, { signal })
  // 2. 校验 records 与大整数字符串分页元信息，防止异常响应污染列表状态
  if (
    !data ||
    !Array.isArray(data.records) ||
    typeof data.total !== 'string' ||
    !/^\d+$/.test(data.total) ||
    typeof data.totalPages !== 'string' ||
    !/^\d+$/.test(data.totalPages)
  ) {
    throw new Error('列表数据加载异常，请刷新列表后重试。')
  }
  return data
}

/**
 * 顺序遍历全部页码以拉取下拉选择器所需的完整选项列表
 * 按每页 100 条连续翻页直至抵达 totalPages，避免数据量超过单页上限时丢失后续选项
 *
 * @param {string} path 资源列表接口路径
 * @param {Object} [params={}] 附加筛选参数
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object[]>} 合并后的全部分页记录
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
 * 读取需要后台登录鉴权的站内私密文件二进制内容
 * 仅允许匹配已知的站内文件或文章附件接口路径，拒绝任意路径穿越或外部地址
 *
 * @param {string} path 带 /api/v1 前缀的站内私密文件读取路径
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Blob>} 通过类型白名单校验的文件 Blob 对象
 */
export async function getFile(path, signal) {
  // 1. 严格校验路径必须属于后台文件或文章附件内容接口
  if (
    !/^\/api\/v1\/admin\/(?:files\/[1-9]\d*|articles\/[1-9]\d*\/files\/[1-9]\d*)\/content$/.test(
      path,
    )
  ) {
    throw new Error('文件地址无效，请从文件列表重新选择。')
  }
  // 2. 去掉 apiRoot 前缀并通过公共请求层拉取二进制响应
  const { data } = await request(path.slice(apiRoot.length), { blob: true, signal })
  return data
}

/**
 * 读取后台私密图片并生成可供浏览器预览的临时 ObjectURL
 * 仅接受 PNG/JPEG/WebP 图片类型，调用方必须在不再展示时负责调用 URL.revokeObjectURL 释放内存
 *
 * @param {string} path 后台私密图片接口路径
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<string>} 临时浏览器 ObjectURL 地址
 */
export async function getImage(path, signal) {
  // 1. 通过受保护文件接口拉取二进制内容并校验必须为可预览图片 MIME
  const data = await getFile(path, signal)
  if (!['image/png', 'image/jpeg', 'image/webp'].includes(data.type)) {
    throw new Error('文件响应不是可预览的 PNG/JPEG/WebP 图片。')
  }
  // 2. 生成临时 ObjectURL 返回给调用方渲染
  return URL.createObjectURL(data)
}

/**
 * 下载外链图片或当前页已生成的临时图片 Blob
 * 直接使用裸 axios（不启用 withCredentials），禁止将后台会话 Cookie 泄露给第三方图片站点
 *
 * @param {string} url 图片外链或临时地址
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Blob>} 校验为 image/* 类型的图片 Blob 对象
 */
export async function downloadImage(url, signal) {
  const { data } = await axios.get(url, { responseType: 'blob', signal })
  if (!data.type.startsWith('image/')) {
    throw new Error('下载结果不是图片。')
  }
  return data
}
