import assert from 'node:assert/strict'
import { afterEach, beforeEach, test } from 'node:test'
import { bindSessionState, http, invalidateSessionRequests, request } from '../src/utils/request.js'
import { syncRowStatus } from '../src/utils/batch.js'
import { publicContentUrl } from '../src/api/file.js'
import * as articleApi from '../src/api/article.js'
import * as authApi from '../src/api/auth.js'
import { getAudioMetadata, reparseAudioMetadata, uploadFile } from '../src/api/file.js'
import { setRequestFailureHandler } from '../src/utils/requestFailure.mjs'

const adapter = http.defaults.adapter
const success = { code: 'OK', data: { id: '9223372036854775807' }, errors: [] }

beforeEach(() => {
  bindSessionState(() => '42', () => {}, () => {})
})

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
  assert.equal(sent.timeout, 600000)
  assert.equal(sent.method, 'post')
  assert.ok(sent.data instanceof FormData)
  assert.equal(sent.data.get('file'), file)
  assert.equal(sent.data.get('usage'), 'ARTICLE_IMAGE')
  assert.notEqual(sent.headers.get('Content-Type'), 'application/json')
  assert.deepEqual(progress, [66, 100])
})

test('音频按扩展名上传，允许空或非标准 MIME，最大 128 MiB', async () => {
  respond(200, success)
  for (const extension of ['mp3', 'wav', 'ogg', 'flac', 'm4a', 'aac', 'opus']) {
    const type = extension === 'opus' ? 'audio/x-opus' : ''
    const file = new File(['abc'], 'song.' + extension.toUpperCase(), { type })
    const result = await uploadFile(file, 'audio', 'SONG')
    assert.equal(result.extension, extension)
  }
  const file = new File(['abc'], 'song.m4a')
  // 只替换浏览器报告的大小，避免分配大文件。
  const limit = 128 * 1024 * 1024
  Object.defineProperty(file, 'size', { value: limit, configurable: true })
  await uploadFile(file, 'audio', 'SONG')
  Object.defineProperty(file, 'size', { value: limit + 1 })
  await assert.rejects(uploadFile(file, 'audio', 'SONG'), /128 MiB/)
})

test('文件预览允许 M4A 和 AAC 响应', async () => {
  for (const type of ['audio/mp4', 'audio/aac']) {
    const file = new Blob(['abc'], { type })
    respond(200, file)
    assert.equal((await request('/admin/files/1/content', { blob: true })).data, file)
  }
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

test('重新解析只使用音频缓存版本，保留字符串 ID 和最新版本', async () => {
  const audioFileId = '9223372036854775807'
  const path = `/admin/files/${audioFileId}/audio-metadata`
  const versions = ['a', 'b'].map((value) => `"${value.repeat(64)}"`)
  const calls = []
  http.defaults.adapter = async (config) => {
    const revision = versions[calls.length]
    calls.push(config)
    return {
      config,
      status: 200,
      data: { ...success, data: { audioFileId, parseStatus: 'READY' } },
      headers: { 'x-revision': revision }
    }
  }

  const initial = await getAudioMetadata(audioFileId)
  const updated = await reparseAudioMetadata(audioFileId, initial.revision)
  assert.equal(calls[0].method, 'get')
  assert.equal(calls[0].url, path)
  assert.equal(calls[1].method, 'post')
  assert.equal(calls[1].url, `${path}/reparse`)
  assert.equal(calls[1].data, undefined)
  assert.equal(calls[1].headers.get('If-Revision'), versions[0])
  assert.equal(updated.revision, versions[1])
  assert.equal(updated.data.audioFileId, audioFileId)
})

test('受保护写入没有有效账号不发送，切号后丢弃成功响应且不重放', async () => {
  let calls = 0
  http.defaults.adapter = async (config) => {
    calls += 1
    return { config, status: 200, data: success, headers: {} }
  }
  await assert.rejects(request('/admin/articles', { method: 'PUT', expectedUserId: null }), /账号/)
  await assert.rejects(authApi.authorize('GITHUB', 'BIND', ''), /账号/)
  assert.equal(calls, 0)
  const pending = request('/admin/articles', { method: 'PUT' })
  invalidateSessionRequests()
  await assert.rejects(pending, { code: 'SESSION_ACCOUNT_CHANGED' })
  assert.equal(calls, 1)
})

test('修改状态仅用本次保存版本，缺失或冲突时不读取新版本重试', async () => {
  const revision = '"' + 'a'.repeat(64) + '"'
  const id = success.data.id
  const calls = []
  http.defaults.adapter = async (config) => {
    calls.push(config)
    return { config, status: 412, data: { code: 'CONFLICT' }, headers: {} }
  }
  await assert.rejects(syncRowStatus('/admin/roles', id, null, 'batch-status'), /重新加载/)
  assert.equal(calls.length, 0)
  await assert.rejects(syncRowStatus('/admin/roles', id, revision, 'batch-status', { status: 0 }), /合并/)
  assert.equal(calls.length, 1)
  assert.equal(calls[0].method, 'put')
  assert.equal(calls[0].url, '/admin/roles/batch-status')
  assert.deepEqual(JSON.parse(calls[0].data), { items: [{ id, revision }], status: 0 })
  assert.equal(calls[0].headers.get('X-Expected-User-Id'), '42')
  assert.equal(calls[0].headers.has('If-Revision'), false)
})

test('第三方登录方式区分空列表、错误响应和无效字段', async () => {
  respond(200, { ...success, data: [] })
  assert.deepEqual((await authApi.getProviders()).data, [])
  respond(200, { ...success, data: [{ source: 'GITHUB' }] })
  await assert.rejects(authApi.getProviders(), /数据异常/)
  respond(503, { code: 'SERVICE_UNAVAILABLE', msg: '服务异常' })
  await assert.rejects(authApi.getProviders(), /服务异常/)
})

test('管理端拒绝算术验证码，附件路径只拼接一次版本并保留原始 ID', async () => {
  const captchaId = 'a'.repeat(43)
  await assert.rejects(authApi.login(false, {}, { captchaId, code: '12' }), /六位数字/)
  assert.equal(publicContentUrl('8', success.data.id), '/api/v1/blog/articles/9223372036854775807/files/8/content')
  assert.equal(publicContentUrl('8'), '/api/v1/blog/music/files/8/content')
})
