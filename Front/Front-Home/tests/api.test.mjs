import assert from 'node:assert/strict'
import { afterEach, beforeEach, test } from 'node:test'
import { apiRoot, http } from '../src/utils/request.js'
import { getOnlineTicket, recordPageView } from '../src/api/analytics.js'
import { getProfile } from '../src/api/personalInfo.js'
import { getSocialLinks } from '../src/api/socialMedia.js'
import { getSiteConfig } from '../src/api/systemConfig.js'
import { setRequestFailureHandler } from '../src/utils/requestFailure.mjs'

const visit = { fingerprint: 'a'.repeat(32), pagePath: '/path?private#fragment' }
const pageView = { ...visit, pageTitle: '  标题  ', referer: 'https://example.test/prev?q=1#top' }
const originalAdapter = http.defaults.adapter
const failures = []

beforeEach(() => {
  setRequestFailureHandler((error) => failures.push(error))
})

afterEach(() => {
  http.defaults.adapter = originalAdapter
  setRequestFailureHandler()
  failures.length = 0
})

/** 只替换网络传输，保留 Axios 的请求序列化和响应解析。 */
function respond(status, data, headers = {}) {
  http.defaults.adapter = async () => ({ status, data, headers })
}

test('公开 GET 只发送 Accept，保留取消信号和空数据', async () => {
  const { signal } = new AbortController()
  let request
  http.defaults.adapter = async (config) => {
    request = config
    return { status: 200, data: '{"code":"OK","msg":"成功","errors":[],"data":null}' }
  }
  assert.equal(await getProfile(signal), null)
  assert.equal(http.getUri(request), apiRoot + '/home/profile')
  assert.equal(request.method, 'get')
  assert.equal(request.signal, signal)
  assert.equal(request.withCredentials, false)
  assert.equal(request.timeout, 15000)
  assert.deepEqual({ ...request.headers.toJSON() }, { Accept: 'application/json' })
  assert.equal(request.validateStatus(429), true)
  assert.equal(request.validateStatus(500), true)

  respond(200, { code: 'OK', msg: '成功', errors: [], data: [] })
  assert.deepEqual(await getSocialLinks(), [])
  assert.equal(await getSiteConfig(), null)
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
    ['/home/analytics/page-views', '/home/analytics/online/tickets']
  )
  const common = { fingerprint: visit.fingerprint, pagePath: '/path', siteCode: 'home' }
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

test('主动取消和 ERR_CANCELED 均返回 AbortError，不触发异常页', async () => {
  await assert.rejects(getProfile(AbortSignal.abort()), { name: 'AbortError' })
  http.defaults.adapter = async () => {
    throw Object.assign(new Error('取消'), { code: 'ERR_CANCELED' })
  }
  await assert.rejects(getProfile(), { name: 'AbortError' })
  assert.deepEqual(failures, [])
})

test('网络故障提示检查网络', async () => {
  http.defaults.adapter = async () => {
    throw new Error('断开连接')
  }
  await assert.rejects(getProfile(), { message: '暂时无法连接服务器，请检查网络后重试。' })
  assert.equal(failures.length, 1)
})

test('429 优先读取 Retry-After，缺失时默认等待 60 秒', async () => {
  respond(429, 'Too Many Requests', { 'retry-after': '17' })
  await assert.rejects(getProfile(), {
    status: 429,
    code: 'RATE_LIMITED',
    retryAfter: 17,
    message: '访问过于频繁，请等待 17 秒后重试。'
  })
  respond(429, '')
  await assert.rejects(getProfile(), { retryAfter: 60 })
  assert.equal(failures.length, 2)
})

test('服务异常和访问封禁触发异常页，普通统计失败留在当前页面', async () => {
  respond(500, { code: 'ERROR', msg: '服务异常' })
  await assert.rejects(getProfile(), { status: 500, code: 'ERROR', message: '服务异常' })
  await assert.rejects(recordPageView(pageView), { status: 500 })
  respond(403, { code: 'ACCESS_BLOCKED' })
  await assert.rejects(getOnlineTicket(visit), { status: 403, code: 'ACCESS_BLOCKED' })
  assert.deepEqual(
    failures.map(({ code }) => code),
    ['ERROR', 'ACCESS_BLOCKED']
  )
})

test('异常响应体按 HTTP 状态决定是否触发异常页', async () => {
  for (const [status, body] of [
    [200, '<html>'],
    [200, null],
    [200, []],
    [200, {}],
    [502, ''],
    [404, '未找到']
  ]) {
    respond(status, body)
    await assert.rejects(getProfile(), {
      message: `服务器返回异常（HTTP ${status}），请稍后重试。`
    })
  }
  assert.equal(failures.length, 5)
})

test('HTTP 和业务码都成功时仍校验 data 及其字段', async () => {
  respond(400, { code: 'OK', msg: '成功', errors: [], data: null })
  await assert.rejects(getProfile(), { status: 400 })
  respond(200, { code: 1, data: null })
  await assert.rejects(getProfile(), { status: 200, code: 1 })
  respond(200, { code: 'OK' })
  await assert.rejects(getProfile(), /接口数据格式异常/)
  respond(200, { code: 'OK', msg: '成功', errors: [], data: {} })
  await assert.rejects(getProfile(), /接口数据格式异常/)
  assert.deepEqual(failures, [])
})

test('拒绝缺少统一响应字段的成功结果，统计必须明确确认写入', async () => {
  respond(200, { code: 'OK', data: null })
  await assert.rejects(getProfile(), /接口数据格式异常/)
  respond(200, { code: 'OK', msg: '成功', errors: [], data: { recorded: false } })
  await assert.rejects(recordPageView(pageView), /接口数据格式异常/)
})

test('业务错误提示为空时仍保留失败状态', async () => {
  respond(400, { code: 'FAILED', msg: '  ' })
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
    respond(200, { code: 'OK', msg: '成功', errors: [], data: [link] })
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
    respond(200, { code: 'OK', msg: '成功', errors: [], data })
    return getProfile()
  }
  const { nickname, tagline, avatar, description } = profile
  assert.deepEqual(await send(profile), { nickname, tagline, avatar, description })
  await assert.rejects(send({ ...profile, location: undefined }), /接口数据格式异常/)
  await assert.rejects(send({ ...profile, nickname: '测'.repeat(65) }), /接口数据格式异常/)
})

test('站点配置校验说明和 UTC 修改时间，仅返回公开展示值', async () => {
  const configValue = {
    title: '主页',
    description: '',
    icp: '',
    publicSecurityRecord: '',
    startDate: '2024-02-29'
  }
  const item = {
    configKey: 'site',
    isPublic: 1,
    description: null,
    updateTime: '2025-02-28T10:15:00.000Z',
    configValue
  }
  function send(data) {
    respond(200, { code: 'OK', msg: '成功', errors: [], data })
    return getSiteConfig()
  }
  assert.deepEqual(await send([item]), configValue)
  await assert.rejects(send([item, item]), /接口数据格式异常/)
  for (const change of [
    { isPublic: 0 },
    { description: undefined },
    { updateTime: '2025-02-29T10:15:00.000Z' },
    { configValue: { ...configValue, title: '' } }
  ]) {
    await assert.rejects(send([{ ...item, ...change }]), /接口数据格式异常/)
  }
})
