import axios, { AxiosHeaders } from 'axios'
import { isCaptchaId, setCaptchaHeaders, validateCaptcha, validateArithmeticCaptcha } from './captcha.mjs'
import { reportRequestFailure } from './requestFailure.mjs'

export const apiRoot = '/api/v1'
export const http = axios.create({
  baseURL: apiRoot,
  timeout: 15000,
  withCredentials: true,
  headers: { Accept: 'application/json', 'Cache-Control': 'no-cache' },
  // 所有 HTTP 状态都交给业务层处理，保留限流提示和会话检查。
  validateStatus: () => true,
})

let sessionVersion = 0
let sessionUserId = () => null
let onExpired = () => {}
let onAccountChanged = () => {}

/**
 * 从当前页面状态读取预期账号，并处理服务端会话变化。
 * @param {Function} readUserId 读取当前用户ID
 * @param {Function} expired 会话失效回调
 * @param {Function} accountChanged 账号切换回调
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

/**
 * 校验业务 ID，接受 Long 范围内的正十进制字符串。
 * @param {unknown} value 待检查的值
 * @returns {boolean} 是否为有效ID
 */
export function isId(value) {
  return typeof value === 'string' && /^[1-9]\d{0,18}$/.test(value)
    && BigInt(value) <= 9223372036854775807n
}

/**
 * 校验公开网页地址，只允许不含用户名和密码的绝对 HTTP(S) 地址。
 * @param {unknown} value 待检查的地址
 * @returns {boolean} 是否允许访问
 */
export function isWebUrl(value) {
  if (typeof value !== 'string' || !/^https?:\/\//i.test(value)
    || /\p{Cc}/u.test(value) || [...value].length > 2048) {
    return false
  }
  try {
    const url = new URL(value)
    return ['http:', 'https:'].includes(url.protocol) && !url.username && !url.password
  } catch {
    return false
  }
}

const publicAttachment = /^\/api\/v1\/blog\/articles\/[1-9]\d*\/files\/[1-9]\d*\/content$/
const musicAttachment = /^\/api\/v1\/blog\/music\/files\/[1-9]\d*\/content$/

/**
 * 检查接口返回的链接和媒体地址，拒绝脚本协议、带凭据的地址和以 // 开头的地址。
 * @param {unknown} value 当前字段值
 * @param {string} [key] 字段名
 * @returns {void}
 */
function validateFields(value, key = '') {
  if (key === 'fileUrls') {
    if (!value || typeof value !== 'object' || Array.isArray(value)
      || !Object.values(value).every(url => isWebUrl(url) && url.startsWith('https://'))) {
      throw new Error('文章附件地址无效。')
    }
    // 映射的键是原始链接，不作为模型字段递归检查。
    return
  }
  if (key === 'captchaId' && isCaptchaId(value)) {
    return
  }
  if (value === null) {
    return
  }
  if (/(?:Id)$/.test(key) && !isId(value)) {
    throw new Error('服务器返回的记录信息异常，请刷新页面后重试；仍失败时请联系站点管理员。')
  }
  if (/(?:Count|Bytes|hotValue)$/.test(key)
    && (typeof value !== 'string' || !/^\d+$/.test(value))) {
    throw new Error('服务器返回的统计数据异常，请刷新页面后重试。')
  }
  if (['avatar', 'coverUrl', 'audioUrl', 'lyricUrl', 'originalUrl', 'website', 'githubUrl', 'authorizationUrl', 'url'].includes(key)
    && !isWebUrl(value)
    && !(key === 'coverUrl' && publicAttachment.test(value))
    && !(['coverUrl', 'audioUrl', 'lyricUrl'].includes(key) && musicAttachment.test(value))
    && !(key === 'url' && typeof value === 'string' && /^mailto:[^\s@?#]+@[^\s@?#]+\.[^\s@?#]+$/.test(value))) {
    throw new Error('接口返回了不支持的链接。')
  }
  if (typeof value === 'object') {
    for (const [field, child] of Object.entries(value)) {
      validateFields(child, field)
    }
  }
}

const text = (value) => typeof value === 'string'
const nullableText = (value) => value === null || text(value)
const count = (value) => text(value) && /^\d+$/.test(value)
const time = (value) => text(value) && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/.test(value)
  && !Number.isNaN(Date.parse(value)) && new Date(value).toISOString() === value
const startDate = (value) => value === null || (text(value) && /^[1-9]\d{3}-\d{2}-\d{2}$/.test(value)
  && time(value + 'T00:00:00.000Z'))
const flag = (value) => value === 0 || value === 1
const slug = (value) => text(value) && /^[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*$/.test(value)

/**
 * 逐项检查响应对象中的必需字段。
 * @param {unknown} value 响应对象
 * @param {object} fields 按字段名组织的校验函数
 * @returns {boolean} 字段是否全部通过校验
 */
function model(value, fields) {
  return !!value && typeof value === 'object' && !Array.isArray(value)
    && Object.entries(fields).every(([key, check]) => check(value[key]))
}

const author = (value) => model(value, { userId: isId, nickname: text, avatar: nullableText })
const category = (value) => model(value, { categoryId: isId, categoryName: text, slug })
const tag = (value) => model(value, { tagId: isId, tagName: text, slug })
const authorProfile = (value) => author(value) && count(value.articleCount)
  && nullableText(value.intro) && time(value.lastPublishTime)
const categoryWithCount = (value) => category(value) && count(value.articleCount) && nullableText(value.description)
const tagWithCount = (value) => tag(value) && count(value.articleCount)
const navigation = (value) => model(value, { articleId: isId, title: text, slug })
const article = (value) => model(value, {
  articleId: isId, title: text, slug, summary: text, author,
  category: (item) => item === null || category(item),
  tags: (items) => Array.isArray(items) && items.every(tag),
  coverUrl: nullableText, articleType: (item) => [1, 2, 3].includes(item),
  isTop: flag, allowComment: flag, viewCount: count, likeCount: count, commentCount: count,
  publishTime: time, updateTime: time,
})
const me = (value) => model(value, {
  userId: isId, username: text, nickname: text, email: nullableText,
  avatar: nullableText, intro: nullableText, hasPassword: (item) => typeof item === 'boolean',
})
const subscription = (value) => model(value, {
  subscriptionId: isId, email: text, status: (item) => [0, 1, 2].includes(item),
})
const linkApplication = (value) => model(value, {
  linkId: isId, linkName: text, url: isWebUrl, avatar: nullableText,
  description: nullableText, sortOrder: Number.isInteger,
  status: (item) => [0, 1, 2].includes(item),
  createTime: time, updateTime: time,
})
const message = (value) => model(value, {
  messageId: isId, content: text, htmlContent: text, contentFormat: flag,
  location: nullableText, userAgentOs: nullableText, userAgentBrowser: nullableText,
  isSecret: flag, isOwn: (item) => typeof item === 'boolean',
  status: (item) => [0, 1, 2].includes(item), createTime: time,
  author: (item) => item === null || author(item),
})
const comment = (value) => model(value, {
  commentId: isId, articleId: isId, content: text, createTime: time,
  location: nullableText, userAgentOs: nullableText, userAgentBrowser: nullableText,
  status: (item) => [0, 1, 2].includes(item),
})
const activityTarget = (value) => model(value, {
  parentId: (id) => id === null || isId(id),
  rootParentId: (id) => id === null || isId(id),
  page: (page) => page === null || (Number.isInteger(page) && page > 0),
})
const discussionDetails = (value) => model(value, {
  siteAuthor: (item) => typeof item === 'boolean',
  siteAdmin: (item) => typeof item === 'boolean',
  replyable: (item) => typeof item === 'boolean',
  replyTarget: (item) => item === null || model(item, { nickname: nullableText, content: text }),
})
const session = (value) => model(value, {
  expiresIn: (item) => Number.isSafeInteger(item) && item > 0, user: me,
})

/**
 * 校验博客接口返回的数据，格式不正确时不更新页面。
 * @param {string} path 接口路径
 * @param {unknown} data 业务数据
 * @param {string} method 请求方法
 * @returns {void}
 */
function validateData(path, data, method) {
  const route = path.split('?')[0]
  const read = method === 'GET'
  let check
  const pageModels = {
    '/blog/articles': article,
    '/blog/categories': categoryWithCount,
    '/blog/tags': tagWithCount,
    '/blog/authors': authorProfile,
    '/blog/archives': (item) => model(item, { month: (month) => /^[1-9]\d{3}-(0[1-9]|1[0-2])$/.test(month), articleCount: count }),
    '/blog/links': (item) => model(item, { linkId: isId, linkName: text, url: isWebUrl, avatar: nullableText, description: nullableText }),
    '/blog/music': (item) => model(item, {
      musicId: isId, title: text, artist: nullableText,
      album: nullableText, coverUrl: nullableText, audioUrl: text, lyricUrl: nullableText,
      lyricType: (type) => type === null || ['lrc', 'txt', 'json'].includes(type),
    }) && (item.lyricUrl === null) === (item.lyricType === null),
    '/blog/messages': (item) => message(item) && count(item.replyCount) && discussionDetails(item),
    '/blog/me/messages': (item) => message(item) && activityTarget(item) && flag(item.notifyReply)
      && (item.editedAt === null || time(item.editedAt)),
    '/blog/me/comments': (item) => comment(item) && activityTarget(item)
      && nullableText(item.articleTitle) && (item.articleSlug === null || slug(item.articleSlug)),
    '/blog/me/liked-articles': (item) => model(item, { article, likedAt: time }),
  }
  if (read && (pageModels[route] || /^\/blog\/articles\/[1-9]\d*\/comments$/.test(route))) {
    const itemCheck = pageModels[route] || ((item) => comment(item)
      && count(item.replyCount) && (item.author === null || author(item.author)) && discussionDetails(item))
    check = (value) => model(value, {
      page: (page) => Number.isInteger(page) && page >= 1 && page <= 100000,
      pageSize: (size) => Number.isInteger(size) && size >= 1 && size <= 100,
      total: count, totalPages: count,
      records: (items) => Array.isArray(items) && items.every(itemCheck),
    })
  } else if (read && /^\/blog\/articles\/[^/]+$/.test(route)) {
    check = (value) => article(value)
      && model(value, {
        markdownContent: text, wordCount: count, readingMinutes: (item) => Number.isInteger(item) && item >= 1,
        prevArticle: (item) => item === null || navigation(item),
        nextArticle: (item) => item === null || navigation(item),
        relatedArticles: (items) => Array.isArray(items) && items.every(navigation),
      })
  } else if (route.endsWith('/like')) {
    check = (value) => model(value, { liked: (item) => typeof item === 'boolean', likeCount: count })
  } else if (read && route.startsWith('/blog/categories/')) {
    check = categoryWithCount
  } else if (read && route.startsWith('/blog/tags/')) {
    check = tagWithCount
  } else if (read && route.startsWith('/blog/authors/')) {
    check = authorProfile
  } else if (route === '/blog/me' || route === '/blog/me/profile' || route === '/blog/auth/register') {
    check = me
  } else if (route === '/blog/auth/login' || route === '/blog/auth/email-login') {
    check = session
  } else if (read && route === '/blog/auth/oauth/providers') {
    check = (value) => Array.isArray(value) && value.every((item) => model(item, { source: text, displayName: text }))
  } else if (read && route === '/blog/me/oauth-bindings') {
    check = (value) => Array.isArray(value) && value.every((item) => model(item, { source: text, createTime: time }))
  } else if (route === '/blog/auth/oauth/exchange') {
    check = (value) => model(value, { operation: (item) => item === 'LOGIN', session })
      || model(value, { operation: (item) => item === 'BIND', binding: (item) => model(item, { source: text, createTime: time }) })
  } else if (route.endsWith('/authorize')) {
    check = (value) => model(value, {
      authorizationUrl: text, expiresIn: (seconds) => Number.isInteger(seconds) && seconds > 0,
    })
  } else if (route === '/blog/me/capabilities') {
    check = (value) => model(value, { permissionCodes: (items) => Array.isArray(items) && items.every(text) })
  } else if (route === '/blog/me/rss-subscription' || route === '/blog/me/rss-subscription/confirm') {
    // 只有查询允许尚无订阅，提交与确认必须拿到实际订阅记录。
    if (method === 'DELETE') {
      check = (value) => value === null
    } else {
      check = (value) => (read && value === null) || subscription(value)
    }
  } else if (route === '/blog/me/link-application' && (read || method === 'POST')) {
    check = read ? (value) => value === null || linkApplication(value) : linkApplication
  } else if (method === 'DELETE' && /^\/blog\/me\/link-application\/[1-9]\d*$/.test(route)) {
    check = (value) => value === null
  } else if (route === '/blog/messages' && method === 'POST') {
    check = message
  } else if (method === 'POST' && /^\/blog\/articles\/[1-9]\d*\/comments$/.test(route)) {
    check = comment
  } else if (read && route === '/blog/profile') {
    check = (value) => value === null || model(value, {
      nickname: text, tagline: text, description: nullableText, avatar: nullableText,
      website: nullableText, githubUrl: nullableText, publicEmail: nullableText, location: nullableText,
    })
  } else if (read && route === '/blog/statistics') {
    check = (value) => model(value, {
      articleCount: count, categoryCount: count, tagCount: count,
      pageViewCount: count, visitorCount: count, todayPageViewCount: count,
    })
  } else if (read && route === '/blog/article-rankings') {
    check = (items) => Array.isArray(items) && items.every((item) => navigation(item) && model(item, {
      summary: text, coverUrl: nullableText, viewCount: count, likeCount: count,
      hotValue: count, publishTime: time,
    }))
  } else if (read && route === '/blog/configs') {
    check = (items) => Array.isArray(items) && items.every((item) => model(item, {
      configKey: (key) => key === 'site', isPublic: (flag) => flag === 1,
      configValue: (value) => model(value, { title: text, description: text, icp: text, publicSecurityRecord: text, startDate }),
    }))
  } else if (read && route === '/blog/social-links') {
    check = (items) => Array.isArray(items) && items.every((item) => model(item, {
      socialId: isId, name: text, url: text,
      icon: (icon) => icon === null || (text(icon) && (/^[\w-]+$/.test(icon) || isWebUrl(icon))),
    }))
  }
  if (check && !check(data)) {
    throw new Error('数据加载异常，请重新加载或联系站点管理员。')
  }
}

class ApiError extends Error {
  constructor(message, status, code) {
    super(message)
    this.status = status
    this.code = code
  }
}

/**
 * 发送博客请求，统一读取 Result 响应、处理登录失效和 Retry-After 等待提示，不自动重试写请求。
 * @param {string} path 相对于API根目录的路径
 * @param {object} [options] 请求配置、正文、版本和验证码
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export async function request(path, {
  body, revision, captcha, expectedUserId, rateLimitInForm = false, method = 'GET', signal
} = {}) {
  // 1. 校验验证码和版本，记录发起请求时的会话。
  // 纯公开内容不依赖会话。讨论、统计和受保护入口才按当前账号核验。
  const route = path.split('?')[0]
  const accountBound = /^\/blog\/(?:me(?:\/|$)|messages$|articles\/[1-9]\d*\/(?:comments|like)$|analytics\/|auth\/(?:logout|oauth\/))/.test(route)
  if (expectedUserId === undefined && accountBound) {
    expectedUserId = sessionUserId()
  }
  const headers = new AxiosHeaders()
  setCaptchaHeaders(headers, captcha)
  if (expectedUserId) {
    headers.set('X-Expected-User-Id', expectedUserId)
  }
  if (body !== undefined) {
    headers.set('Content-Type', 'application/json')
  }
  if (revision !== undefined) {
    if (typeof revision !== 'string' || !/^"[^"\r\n]+"$/.test(revision)) {
      throw new Error('缺少有效编辑版本，请重新加载详情。')
    }
    headers.set('If-Revision', revision)
  }
  const requestSessionVersion = sessionVersion

  // 2. 只将连接失败上报为网络错误，取消请求交给组件处理。
  let response
  try {
    response = await http.request({ signal, url: path, method, headers, data: body })
  } catch (error) {
    if (axios.isCancel(error) || error?.code === 'ERR_CANCELED') {
      throw new DOMException(error.message, 'AbortError')
    }
    if (error.name === 'AbortError') {
      throw error
    }
    throw reportRequestFailure(new Error('暂时无法连接服务器，请检查网络后重试。'), path, method)
  }

  // 3. 限流响应即使没有 JSON，也按 Retry-After 提示等待。
  const result = response.data
  if (response.status === 429) {
    const seconds = response.headers.get('Retry-After')
    const prefix = typeof result?.msg === 'string' && result.msg.includes('友链申请次数')
      ? result.msg
      : '请求过于频繁'
    const error = new ApiError(/^\d+$/.test(seconds || '')
      ? `${prefix}，请等待 ${seconds} 秒后重试。`
      : `${prefix}，请稍后重试。`, 429, 'RATE_LIMITED')
    const delay = Number(seconds)
    error.retryAfter = Number.isSafeInteger(delay) && delay > 0 ? delay : 60
    throw rateLimitInForm ? error : reportRequestFailure(error, path, method)
  }
  const ok = response.status >= 200 && response.status < 300
  if (!result || Object.getPrototypeOf(result) !== Object.prototype || !Object.keys(result).length) {
    const error = new Error(`服务器返回异常（HTTP ${response.status}）。`)
    throw ok || response.status >= 500 ? reportRequestFailure(error, path, method) : error
  }
  if (!ok || result.code !== 'OK') {
    if (response.status === 401 && result?.code === 'UNAUTHENTICATED'
      && requestSessionVersion === sessionVersion) {
      onExpired()
    }
    if (response.status === 409 && result?.code === 'SESSION_ACCOUNT_CHANGED'
      && requestSessionVersion === sessionVersion) {
      onAccountChanged()
    }
    let message = typeof result?.msg === 'string' && result.msg.trim() ? result.msg : `请求失败（HTTP ${response.status}）。`
    if (response.status === 412) {
      message = '内容已更新，请保留当前输入，重新加载详情后合并修改。'
    } else if (response.status === 428) {
      message = '缺少编辑版本，请重新加载详情后操作。'
    }
    const error = new ApiError(message, response.status, result?.code)
    if (Array.isArray(result.errors)) {
      error.fields = result.errors.filter(item => text(item?.field) && text(item.message))
    }
    throw response.status >= 500 || result?.code === 'ACCESS_BLOCKED' ? reportRequestFailure(error, path, method) : error
  }

  // 账号切换后，旧请求即使成功也不能更新新账号的数据或触发后续操作。
  if (expectedUserId && requestSessionVersion !== sessionVersion) {
    throw new ApiError('登录账号已变化，请核对当前账号后重新确认。', 409, 'SESSION_ACCOUNT_CHANGED')
  }

  // 4. 校验响应字段和各接口的数据格式。
  if (!Object.hasOwn(result, 'data') || !Array.isArray(result.errors)) {
    throw new Error('服务器返回的数据异常，请刷新页面后重试；仍失败时请联系站点管理员。')
  }
  if (path === '/blog/auth/captcha') {
    validateCaptcha(result.data)
  }
  if (path === '/blog/auth/math-captcha') {
    validateArithmeticCaptcha(result.data)
  }
  validateFields(result.data)
  validateData(path, result.data, method)
  return { data: result.data, revision: response.headers.get('X-Revision') ?? null }
}

/**
 * 拼接非空查询条件，保留数字 0 和字符串 ID。
 * @param {object} [params] 查询条件
 * @returns {string} 带问号的查询串或空串
 */
export function queryString(params = {}) {
  const query = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) {
    if (value !== '' && value !== null && value !== undefined) {
      query.set(key, String(value))
    }
  }
  return query.size ? `?${query}` : ''
}

/**
 * 分页计数保留字符串，只将普通页码作为数字使用。
 * @param {string} path 列表路径
 * @param {object} [params] 分页和筛选条件
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 校验后的分页数据
 */
export async function getPage(path, params = {}, signal) {
  const { data } = await request(`${path}${queryString(params)}`, { signal })
  return data
}

/**
 * 读取 URL 中的页码，无效值回到第一页，最大取 100000。
 * @param {unknown} value 路由页码
 * @returns {number} 有效页码
 */
export function pageNumber(value) {
  if (typeof value !== 'string' || !/^[1-9]\d{0,5}$/.test(value)) {
    return 1
  }
  return Math.min(Number(value), 100000)
}
