import assert from 'node:assert/strict'
import { afterEach, beforeEach, test } from 'node:test'
import { apiRoot, http } from '../src/utils/request.js'
import { getProfile, getSocialLinks } from '../src/api/personalInfo.js'
import { getExperiences } from '../src/api/experience.js'
import { getSkills } from '../src/api/skill.js'
import { getOnlineTicket, recordPageView } from '../src/api/analytics.js'
import { setRequestFailureHandler } from '../src/utils/requestFailure.mjs'

const visit = { fingerprint: 'a'.repeat(32), pagePath: '/path?private#fragment' }
const pageView = { ...visit, pageTitle: '  标题  ', referer: 'https://example.test/prev?q=1#top' }
const originalAdapter = http.defaults.adapter
let reports

beforeEach(() => {
  reports = []
  setRequestFailureHandler((error) => reports.push(error))
})

afterEach(() => {
  http.defaults.adapter = originalAdapter
  setRequestFailureHandler()
})

/** 只替换网络传输，保留 Axios 的请求和响应转换。 */
function respond(data, status = 200, headers = {}) {
  http.defaults.adapter = async () => ({ data, status, headers })
}

test('公开资料允许为空，跨域 GET 只发送 Accept', async () => {
  let request
  http.defaults.adapter = async (config) => {
    request = config
    return { status: 200, data: '{"code":"OK","msg":"成功","errors":[],"data":null}' }
  }
  assert.equal(await getProfile(), null)
  assert.equal(http.getUri(request), `${apiRoot}/cv/profile`)
  assert.equal(request.method, 'get')
  assert.equal(request.withCredentials, false)
  assert.equal(request.timeout, 15000)
  assert.deepEqual({ ...request.headers.toJSON() }, { Accept: 'application/json' })
})

test('技能逐页读取并保留大整数 ID', async () => {
  const pages = []
  const ids = Array.from(
    Array(101).keys(),
    (index) => '900719925474099' + String(index).padStart(3, '0')
  )
  const { signal } = new AbortController()
  http.defaults.adapter = async ({ params, signal: received }) => {
    assert.equal(received, signal)
    pages.push(params)
    const start = (params.page - 1) * params.pageSize
    const records = ids.slice(start, start + params.pageSize).map((skillId) => ({
      skillId,
      name: '测试',
      icon: null,
      description: null,
      sortOrder: 1
    }))
    const data = { ...params, total: '101', totalPages: '2', records }
    return { status: 200, data: { code: 'OK', msg: '成功', errors: [], data } }
  }
  const skills = await getSkills(signal)
  assert.equal(Object.hasOwn(skills[0], 'sortOrder'), false)
  assert.deepEqual(pages, [
    { page: 1, pageSize: 100 },
    { page: 2, pageSize: 100 }
  ])
  assert.deepEqual(
    skills.map((skill) => skill.skillId),
    ids
  )
})

test('浏览和取票只提交各自协议字段，均传递取消信号', async () => {
  const requests = []
  const { signal } = new AbortController()
  const ticket = 'b'.repeat(43)
  const browserId = 'c'.repeat(32)
  http.defaults.adapter = async (config) => {
    requests.push(config)
    const issued = config.url.endsWith('/tickets')
    const data = issued ? { ticket, expiresIn: 30 } : { recorded: true }
    return { status: issued ? 201 : 200, data: { code: 'OK', msg: '成功', errors: [], data } }
  }

  await recordPageView({ ...pageView, articleId: '1', browserId }, signal)
  assert.equal(await getOnlineTicket({ ...pageView, browserId }, signal), ticket)
  assert.deepEqual(
    requests.map(({ url }) => url),
    ['/cv/analytics/page-views', '/cv/analytics/online/tickets']
  )
  const common = { fingerprint: visit.fingerprint, pagePath: '/path', siteCode: 'cv' }
  assert.deepEqual(
    requests.map(({ data }) => JSON.parse(data)),
    [
      { ...common, pageTitle: '标题', referer: 'https://example.test/prev', articleId: null },
      { ...common, browserId }
    ]
  )
  for (const request of requests) {
    assert.equal(request.method, 'post')
    assert.equal(request.signal, signal)
    assert.equal(request.headers.getContentType(), 'application/json')
  }
})

test('拒绝异常票据和非法站内路径，空标题和过长来源按协议传 null', async () => {
  let body
  http.defaults.adapter = async (config) => {
    body = JSON.parse(config.data)
    const data = config.url.endsWith('/tickets')
      ? { ticket: 't'.repeat(43), expiresIn: 31 }
      : { recorded: true }
    return { status: 200, data: { code: 'OK', msg: '成功', errors: [], data } }
  }
  for (const change of [
    { pagePath: '//other.test' },
    { pagePath: '/%2e%2e/other' },
    { pagePath: '/%zz' },
    { fingerprint: 'bad' },
    { browserId: 'bad' }
  ]) {
    await assert.rejects(getOnlineTicket({ ...visit, ...change }), { code: 'VALIDATION_ERROR' })
  }
  assert.equal(body, undefined)
  await assert.rejects(getOnlineTicket(visit), { code: 'VALIDATION_ERROR' })
  assert.equal(Object.hasOwn(body, 'browserId'), false)
  await recordPageView({
    ...pageView,
    pageTitle: ' ',
    referer: 'https://example.test/' + 'a'.repeat(2048)
  })
  assert.equal(body.pageTitle, null)
  assert.equal(body.referer, null)
})

test('取消信号和 ERR_CANCELED 均转成 AbortError 且不上报', async () => {
  http.defaults.adapter = async () => {
    throw Object.assign(new Error(), { code: 'ERR_CANCELED' })
  }
  await assert.rejects(getProfile(AbortSignal.abort()), { name: 'AbortError' })
  await assert.rejects(getProfile(), { name: 'AbortError' })
  assert.deepEqual(reports, [])
})

test('网络失败上报统一提示', async () => {
  http.defaults.adapter = async () => {
    throw new Error('offline')
  }
  await assert.rejects(getProfile(), /暂时无法连接服务器，请检查网络后重试。/)
  assert.equal(reports.length, 1)
})

test('429 优先读取 Retry-After，缺失时默认等待 60 秒', async () => {
  respond('busy', 429, { 'retry-after': '12' })
  await assert.rejects(getProfile(), {
    status: 429,
    code: 'RATE_LIMITED',
    retryAfter: 12,
    message: '访问过于频繁，请等待 12 秒后重试。'
  })
  respond('', 429)
  await assert.rejects(getProfile(), { retryAfter: 60 })
  assert.equal(reports.length, 2)
})

test('上报服务端故障和统计接口封禁，普通统计失败留在当前页面', async () => {
  respond({ code: 'FAILED', msg: '服务异常' }, 500)
  await assert.rejects(getProfile(), { status: 500, code: 'FAILED', message: '服务异常' })
  await assert.rejects(recordPageView(pageView), { status: 500 })
  respond({ code: 'ACCESS_BLOCKED' }, 403)
  await assert.rejects(recordPageView(pageView), { status: 403, code: 'ACCESS_BLOCKED' })
  assert.deepEqual(
    reports.map((error) => error.code),
    ['FAILED', 'ACCESS_BLOCKED']
  )
})

test('异常响应仅在成功状态或服务端故障时上报', async () => {
  for (const [status, body] of [
    [200, '<html>'],
    [200, null],
    [200, []],
    [200, {}],
    [502, ''],
    [404, '失效']
  ]) {
    respond(body, status)
    await assert.rejects(getProfile(), {
      message: `服务器返回异常（HTTP ${status}），请稍后重试。`
    })
  }
  assert.equal(reports.length, 5)
})

test('成功码缺少 data 或资料字段不完整时拒绝展示', async () => {
  respond({ code: 'OK' })
  await assert.rejects(getProfile(), /接口数据格式异常/)
  respond({ code: 'OK', msg: '成功', errors: [], data: {} })
  await assert.rejects(getProfile(), /接口数据格式异常/)
})

test('拒绝缺少统一响应字段的成功结果，统计必须明确确认写入', async () => {
  respond({ code: 'OK', data: null })
  await assert.rejects(getProfile(), /接口数据格式异常/)
  respond({ code: 'OK', msg: '成功', errors: [], data: { recorded: false } })
  await assert.rejects(recordPageView(pageView), /接口数据格式异常/)
})

test('业务错误提示为空时仍保留失败状态', async () => {
  respond({ code: 'FAILED', msg: '  ' }, 400)
  await assert.rejects(getSocialLinks(), { status: 400, message: '请求失败（HTTP 400）。' })
})

test('社交链接保留最大字符串 ID，拒绝非法地址、缺少名称和越界 ID', async () => {
  const item = {
    socialId: '9223372036854775807',
    name: '联系',
    icon: null,
    url: 'mailto:hi+test@example.test',
    sortOrder: 1
  }
  function send(link) {
    respond({ code: 'OK', msg: '成功', errors: [], data: [link] })
    return getSocialLinks()
  }
  const { socialId, name, icon, url } = item
  assert.deepEqual(await send(item), [{ socialId, name, icon, url }])
  for (const change of [
    { url: 'javascript:alert(1)' },
    { url: 'https:example.test' },
    { url: 'https://user:password@example.test' },
    { url: 'mailto:hi%0d%0a@example.test' },
    { url: 'mailto:hi%2cother@example.test' },
    { url: 'mailto:hi%3fbcc@example.test' },
    { url: 'mailto:hi%zz@example.test' },
    { name: ' ' },
    { name: '测'.repeat(65) },
    { sortOrder: '1' },
    { url: 'https://example.test/' + 'a'.repeat(2048) },
    { socialId: '9223372036854775808' },
    { socialId: 1 }
  ]) {
    await assert.rejects(send({ ...item, ...change }), /接口数据格式异常/)
  }
})

test('访客存储不可用时同一页面仍能复用符合协议的匿名标识', async (t) => {
  const original = Object.getOwnPropertyDescriptor(globalThis, 'localStorage')
  Object.defineProperty(globalThis, 'localStorage', {
    configurable: true,
    get() {
      throw new Error('存储不可用')
    }
  })
  t.after(() => {
    if (original) {
      Object.defineProperty(globalThis, 'localStorage', original)
    } else {
      delete globalThis.localStorage
    }
  })
  const { getFingerprint } = await import('../src/utils/tracking.js')
  const fingerprint = getFingerprint()
  assert.match(fingerprint, /^[A-Za-z0-9-]{16,150}$/)
  assert.equal(getFingerprint(), fingerprint)
})

test('资料完整校验后只保留页面展示字段', async () => {
  const profile = {
    nickname: '测'.repeat(64),
    tagline: '',
    description: '简介',
    avatar: null,
    website: 'https://example.test',
    publicEmail: 'hi@example.test',
    githubUrl: null,
    location: '长沙'
  }
  function send(data) {
    respond({ code: 'OK', msg: '成功', errors: [], data })
    return getProfile()
  }
  const { nickname, tagline, avatar, website, publicEmail, githubUrl } = profile
  assert.deepEqual(await send(profile), {
    nickname,
    tagline,
    avatar,
    website,
    publicEmail,
    githubUrl
  })
  await assert.rejects(send({ ...profile, location: undefined }), /接口数据格式异常/)
  await assert.rejects(send({ ...profile, nickname: '测'.repeat(65) }), /接口数据格式异常/)
})

test('经历仅接收合法日期范围与服务端 HTML，保留分组字段', async () => {
  const item = {
    experienceId: '1',
    experienceType: 2,
    title: '项目',
    subtitle: null,
    logoUrl: null,
    startDate: '2025-01-01',
    endDate: null,
    htmlContent: '<p>内容</p>'
  }
  function send(change) {
    const records = [{ ...item, sortOrder: 0, ...change }]
    const data = { page: 1, pageSize: 100, total: '1', totalPages: '1', records }
    respond({ code: 'OK', msg: '成功', errors: [], data })
    return getExperiences()
  }
  assert.deepEqual(await send({}), [item])
  for (const change of [
    { endDate: '2024-12-31' },
    { startDate: '2025-02-29' },
    { htmlContent: undefined },
    { experienceType: 3 }
  ]) {
    await assert.rejects(send(change), /接口数据格式异常/)
  }
})
