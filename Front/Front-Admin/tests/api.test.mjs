import assert from 'node:assert/strict'
import { afterEach, test } from 'node:test'
import { bindSessionState, http, invalidateSessionRequests, request } from '../src/utils/request.js'
import * as articleApi from '../src/api/article.js'
import * as authApi from '../src/api/auth.js'
import { uploadFile } from '../src/api/file.js'
import { setRequestFailureHandler } from '../src/shared/requestFailure.mjs'

const adapter = http.defaults.adapter
const success = { code: 'OK', data: { id: '9223372036854775807' }, errors: [] }

afterEach(() => {
  http.defaults.adapter = adapter
  bindSessionState(() => null, () => {}, () => {})
  setRequestFailureHandler()
})

/** 只替换网络传输，保留 Axios 的请求和响应转换。 */
function respond(status, data, headers = {}) {
  http.defaults.adapter = async (config) => ({ config, status, data, headers })
}

test('提交时保留账号、验证码和带引号的编辑版本', async () => {
  let sent
  http.defaults.adapter = async (config) => {
    sent = config
    return { config, status: 200, data: JSON.stringify(success), headers: { 'x-revision': '"2"' } }
  }
  const captcha = { captchaId: 'a'.repeat(43), code: '001234' }
  const result = await request('/admin/articles', {
    method: 'PATCH', body: { title: null }, expectedUserId: '42', revision: '"1"', captcha,
  })
  assert.deepEqual(result, { data: success.data, revision: '"2"' })
  assert.equal(sent.baseURL, '/api/v1')
  assert.equal(sent.withCredentials, true)
  assert.equal(sent.timeout, 300000)
  assert.equal(sent.headers.get('Accept'), 'application/json')
  assert.equal(sent.headers.get('Cache-Control'), 'no-cache')
  assert.equal(sent.headers.get('If-Revision'), '"1"')
  assert.equal(sent.headers.get('X-Expected-User-Id'), '42')
  assert.equal(sent.headers.get('X-Captcha-Code'), captcha.code)
  assert.equal(sent.headers.get('X-Captcha-Id'), captcha.captchaId)
  assert.deepEqual(JSON.parse(sent.data), { title: null })
  respond(200, success)
  assert.equal((await request('/admin/articles')).revision, null)
  respond(200, { ...success, data: { id: 42 } })
  await assert.rejects(request('/admin/articles'), /记录信息异常/)
})

test('上传原始表单，忽略未知总量并对百分比向下取整和封顶', async () => {
  const file = new File(['abc'], 'test.png', { type: 'image/png' })
  const progress = []
  let sent
  http.defaults.adapter = async (config) => {
    sent = config
    config.onUploadProgress({ loaded: 1, total: 0 })
    config.onUploadProgress({ loaded: 2, total: 3 })
    config.onUploadProgress({ loaded: 4, total: 3 })
    return { config, status: 200, data: success, headers: {} }
  }
  const result = await uploadFile(file, 'image', 'ARTICLE_IMAGE', (value) => progress.push(value))
  assert.deepEqual(result, { file: success.data, extension: 'png' })
  assert.equal(sent.url, '/admin/files')
  assert.equal(sent.method, 'post')
  assert.ok(sent.data instanceof FormData)
  assert.equal(sent.data.get('file'), file)
  assert.equal(sent.data.get('usage'), 'ARTICLE_IMAGE')
  assert.notEqual(sent.headers.get('Content-Type'), 'application/json')
  assert.deepEqual(progress, [66, 100])
})

test('取消请求统一抛出 AbortError，保留调用方的取消原因', async () => {
  http.defaults.adapter = async () => {
    throw Object.assign(new Error(), { code: 'ERR_CANCELED' })
  }
  await assert.rejects(request('/admin/files'), { name: 'AbortError' })
  const signal = AbortSignal.abort()
  await assert.rejects(request('/admin/files', { signal }), (error) => error === signal.reason)
})

test('限流读取等待秒数，表单自行处理时不触发全局错误', async () => {
  const failures = []
  setRequestFailureHandler((error) => failures.push(error))
  respond(429, '', { 'retry-after': '17' })
  await assert.rejects(request('/admin/files', { fatalFailure: true, rateLimitInForm: true }),
    { status: 429, retryAfter: 17, code: 'RATE_LIMITED' })
  assert.equal(failures.length, 0)
  respond(429, '', { 'Retry-After': '9' })
  await assert.rejects(request('/admin/files', { fatalFailure: true }), { retryAfter: 9 })
  assert.equal(failures[0].retryAfter, 9)
})

test('登录失效和账号变化只处理当前会话，下载错误也能读取业务码', async () => {
  const events = []
  bindSessionState(() => '1', () => events.push(401), () => events.push(409))
  for (const [status, code] of [[401, 'UNAUTHENTICATED'], [409, 'SESSION_ACCOUNT_CHANGED']]) {
    respond(status, new Blob([JSON.stringify({ code })]))
    await assert.rejects(request('/admin/files', { blob: true }), { status, code })
    respond(status, { code })
    const pending = request('/admin/files')
    invalidateSessionRequests()
    await assert.rejects(pending, { status, code })
  }
  assert.deepEqual(events, [401, 409])
})

test('版本冲突和缺少版本分别提示合并和重新加载', async () => {
  respond(412, { code: 'CONFLICT' })
  await assert.rejects(request('/admin/articles'), /合并修改/)
  respond(428, { code: 'REQUIRED' })
  await assert.rejects(request('/admin/articles'), /缺少编辑版本/)
})

test('异常响应按 HTTP 状态上报，站点封禁始终上报', async () => {
  const failures = []
  setRequestFailureHandler((error) => failures.push(error))
  for (const [status, data] of [[200, '<html>'], [200, []], [200, {}], [502, 'bad'], [404, null]]) {
    respond(status, data)
    await assert.rejects(request('/admin/files', { fatalFailure: true }),
      { message: `服务器返回异常（HTTP ${status}）。` })
  }
  assert.equal(failures.length, 4)
  respond(403, { code: 'ACCESS_BLOCKED' })
  await assert.rejects(request('/admin/files'), { code: 'ACCESS_BLOCKED' })
  assert.equal(failures[4].code, 'ACCESS_BLOCKED')
})

test('下载只接受白名单中的文件类型', async () => {
  const file = new Blob(['image'], { type: 'image/png' })
  respond(200, file)
  assert.equal((await request('/admin/files', { blob: true })).data, file)
  respond(200, new Blob(['html'], { type: 'text/html' }))
  await assert.rejects(request('/admin/files', { blob: true }), /无法读取此文件/)
})

test('文章新增忽略旧版本，编辑和发布使用各自最新版本', async () => {
  const sent = []
  http.defaults.adapter = async (config) => {
    sent.push(config)
    return { config, status: 200, data: success, headers: { 'x-revision': '"2"' } }
  }
  const body = { title: '测试' }
  const id = success.data.id
  await articleApi.save(null, body, '"old"')
  const saved = await articleApi.save(id, body, '"1"')
  await articleApi.updateStatus({ items: [{ id, revision: saved.revision }], status: 1 })
  assert.deepEqual(sent.map(({ method, url }) => [method, url]), [
    ['post', '/admin/articles'],
    ['put', `/admin/articles/${id}`],
    ['put', '/admin/articles/batch-status'],
  ])
  assert.equal(sent[0].headers.has('If-Revision'), false)
  assert.equal(sent[1].headers.get('If-Revision'), '"1"')
  assert.deepEqual(JSON.parse(sent[2].data), { items: [{ id, revision: '"2"' }], status: 1 })
})

test('第三方绑定使用发起账号，平台名称按路径段编码', async () => {
  bindSessionState(() => '2', () => {}, () => {})
  let sent
  http.defaults.adapter = async (config) => {
    sent = config
    return { config, status: 200, data: success, headers: {} }
  }
  await authApi.authorize('a/b', 'BIND', '1')
  assert.equal(sent.url, '/admin/auth/oauth/a%2Fb/authorize')
  assert.equal(sent.headers.get('X-Expected-User-Id'), '1')
  assert.deepEqual(JSON.parse(sent.data), { operation: 'BIND' })
})
