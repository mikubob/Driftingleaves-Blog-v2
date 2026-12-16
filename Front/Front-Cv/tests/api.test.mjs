import assert from 'node:assert/strict'
import { afterEach, beforeEach, test } from 'node:test'
import { apiRoot, http } from '../src/utils/request.js'
import { getProfile } from '../src/api/personalInfo.js'
import { getSkills } from '../src/api/skill.js'
import { getOnlineTicket, recordPageView } from '../src/api/analytics.js'
import { setRequestFailureHandler } from '../src/shared/requestFailure.mjs'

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
    return { status: 200, data: '{"code":"OK","data":null}' }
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
  const ids = ['9007199254740993', '9007199254740994']
  http.defaults.adapter = async ({ params }) => {
    pages.push(params)
    const skillId = ids[params.page - 1]
    const records = [{ skillId, name: '测试', icon: null, description: null, sortOrder: 1 }]
    const data = { ...params, total: '2', totalPages: '2', records }
    return { status: 200, data: { code: 'OK', data } }
  }
  const skills = await getSkills()
  assert.deepEqual(pages, [{ page: 1, pageSize: 100 }, { page: 2, pageSize: 100 }])
  assert.deepEqual(skills.map((skill) => skill.skillId), ids)
})

test('浏览记录和在线票据由 Axios 序列化为 JSON', async () => {
  const requests = []
  const ticket = { ticket: 'a'.repeat(43), expiresIn: 30 }
  http.defaults.adapter = async (config) => {
    requests.push(config)
    const data = requests.length === 1 ? { recorded: true } : ticket
    return { status: 200, data: { code: 'OK', data } }
  }
  assert.deepEqual(await recordPageView({ path: '/' }), { recorded: true })
  assert.deepEqual(await getOnlineTicket({}), ticket)
  assert.deepEqual(requests.map((request) => request.url), [
    '/cv/analytics/page-views', '/cv/analytics/online/tickets',
  ])
  assert.deepEqual(requests.map((request) => JSON.parse(request.data)), [{ path: '/' }, {}])
  for (const request of requests) {
    assert.equal(request.method, 'post')
    assert.equal(request.headers.get('Content-Type'), 'application/json')
  }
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
    status: 429, code: 'RATE_LIMITED', retryAfter: 12, message: '访问过于频繁，请等待 12 秒后重试。',
  })
  respond('', 429)
  await assert.rejects(getProfile(), { retryAfter: 60 })
  assert.equal(reports.length, 2)
})

test('上报服务端故障和统计接口封禁，普通统计失败留在当前页面', async () => {
  respond({ code: 'FAILED', msg: '服务异常' }, 500)
  await assert.rejects(getProfile(), { status: 500, code: 'FAILED', message: '服务异常' })
  await assert.rejects(recordPageView({}), { status: 500 })
  respond({ code: 'ACCESS_BLOCKED' }, 403)
  await assert.rejects(recordPageView({}), { status: 403, code: 'ACCESS_BLOCKED' })
  assert.deepEqual(reports.map((error) => error.code), ['FAILED', 'ACCESS_BLOCKED'])
})

test('异常响应仅在成功状态或服务端故障时上报', async () => {
  for (const [status, body] of [[200, '<html>'], [200, null], [200, []], [200, {}], [502, ''], [404, '失效']]) {
    respond(body, status)
    await assert.rejects(getProfile(), { message: `服务器返回异常（HTTP ${status}），请稍后重试。` })
  }
  assert.equal(reports.length, 5)
})

test('成功码缺少 data 或资料字段不完整时拒绝展示', async () => {
  respond({ code: 'OK' })
  await assert.rejects(getProfile(), /接口数据格式异常/)
  respond({ code: 'OK', data: {} })
  await assert.rejects(getProfile(), /接口数据格式异常/)
})
