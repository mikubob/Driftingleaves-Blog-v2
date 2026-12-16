import assert from 'node:assert/strict'
import { afterEach, beforeEach, test } from 'node:test'
import { apiRoot, http } from '../src/utils/request.js'
import { getOnlineTicket, recordPageView } from '../src/api/analytics.js'
import { getProfile } from '../src/api/personalInfo.js'
import { getSocialLinks } from '../src/api/socialMedia.js'
import { getSiteConfig } from '../src/api/systemConfig.js'
import { setRequestFailureHandler } from '../src/shared/requestFailure.mjs'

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
  http.defaults.adapter = async (config) => ({ config, status, data, headers })
}

test('公开 GET 只发送 Accept，保留取消信号和空数据', async () => {
  const { signal } = new AbortController()
  let request
  http.defaults.adapter = async (config) => {
    request = config
    return { config, status: 200, data: '{"code":"OK","data":null}' }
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

  respond(200, { code: 'OK', data: [] })
  assert.deepEqual(await getSocialLinks(), [])
  assert.equal(await getSiteConfig(), null)
})

test('浏览统计和在线票据以 JSON 提交', async () => {
  const payload = { siteCode: 'home', pagePath: '/' }
  const ticket = { ticket: 'a'.repeat(43), expiresIn: 30 }
  const requests = []
  http.defaults.adapter = async (config) => {
    requests.push(config)
    const data = requests.length === 1 ? { recorded: true } : ticket
    return { config, status: 200, data: { code: 'OK', data } }
  }
  assert.deepEqual(await recordPageView(payload), { recorded: true })
  assert.deepEqual(await getOnlineTicket(payload), ticket)
  assert.deepEqual(requests.map(({ url }) => url), [
    '/home/analytics/page-views',
    '/home/analytics/online/tickets',
  ])
  for (const request of requests) {
    assert.equal(request.method, 'post')
    assert.equal(request.headers.getContentType(), 'application/json')
    assert.deepEqual(JSON.parse(request.data), payload)
  }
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
    status: 429, code: 'RATE_LIMITED', retryAfter: 17, message: '访问过于频繁，请等待 17 秒后重试。',
  })
  respond(429, '')
  await assert.rejects(getProfile(), { retryAfter: 60 })
  assert.equal(failures.length, 2)
})

test('服务异常和访问封禁触发异常页，普通统计失败留在当前页面', async () => {
  respond(500, { code: 'ERROR', msg: '服务异常' })
  await assert.rejects(getProfile(), { status: 500, code: 'ERROR', message: '服务异常' })
  await assert.rejects(recordPageView({}), { status: 500 })
  respond(403, { code: 'ACCESS_BLOCKED' })
  await assert.rejects(getOnlineTicket({}), { status: 403, code: 'ACCESS_BLOCKED' })
  assert.deepEqual(failures.map(({ code }) => code), ['ERROR', 'ACCESS_BLOCKED'])
})

test('异常响应体按 HTTP 状态决定是否触发异常页', async () => {
  for (const [status, body] of [[200, '<html>'], [200, null], [200, []], [200, {}], [502, ''], [404, '未找到']]) {
    respond(status, body)
    await assert.rejects(getProfile(), { message: `服务器返回异常（HTTP ${status}），请稍后重试。` })
  }
  assert.equal(failures.length, 5)
})

test('HTTP 和业务码都成功时仍校验 data 及其字段', async () => {
  respond(400, { code: 'OK', data: null })
  await assert.rejects(getProfile(), { status: 400 })
  respond(200, { code: 1, data: null })
  await assert.rejects(getProfile(), { status: 200, code: 1 })
  respond(200, { code: 'OK' })
  await assert.rejects(getProfile(), /接口数据格式异常/)
  respond(200, { code: 'OK', data: {} })
  await assert.rejects(getProfile(), /接口数据格式异常/)
  assert.deepEqual(failures, [])
})
