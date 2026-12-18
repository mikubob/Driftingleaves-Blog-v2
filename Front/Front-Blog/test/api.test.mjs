import assert from 'node:assert/strict'
import { afterEach, test } from 'node:test'
import axios from 'axios'
import { createPinia } from 'pinia'
import { useBlogStore } from '../src/stores/modules/blog.js'
import { getCurrentUser, profileChanges, updateProfile } from '../src/api/account.js'
import { getOnlineTicket } from '../src/api/analytics.js'
import { getArticlePage, setArticleLike } from '../src/api/article.js'
import { authorizeOAuth, getCaptcha, requestEmailCode } from '../src/api/auth.js'
import { getLinkApplication } from '../src/api/link.js'
import { bindSessionState, http, invalidateSessionRequests, request } from '../src/utils/request.js'
import { setRequestFailureHandler } from '../src/utils/requestFailure.mjs'
import { findLyricText, loadLyrics, lyricsHttp, parseLyrics } from '../src/utils/lyrics.js'
import { notFoundHttp, reportNotFound } from '../src/utils/notFound.mjs'

const apiAdapter = http.defaults.adapter
const lyricsAdapter = lyricsHttp.defaults.adapter
const notFoundAdapter = notFoundHttp.defaults.adapter
const path = '/blog/articles/1/like'
const lyricUrl = 'https://example.org/music.lrc'
const maxBytes = 1024 * 1024

function streamOf(...chunks) {
  let index = 0
  return new ReadableStream({
    pull(controller) {
      if (index < chunks.length) {
        controller.enqueue(chunks[index++])
      } else {
        controller.close()
      }
    },
  })
}

// 仅替换传输层，保留 Axios 的请求序列化、响应转换和取消处理。
afterEach(() => {
  http.defaults.adapter = apiAdapter
  lyricsHttp.defaults.adapter = lyricsAdapter
  notFoundHttp.defaults.adapter = notFoundAdapter
  bindSessionState(() => null, () => {}, () => {})
  setRequestFailureHandler()
})

test('公开歌单保留 CDN 封面、音频和歌词绝对地址', async () => {
  const root = 'https://cdn.example.org/files/'
  const track = {
    musicId: '1', title: '歌曲', artist: null, album: null, lyricType: 'lrc',
    audioUrl: root + 'a.mp3', coverUrl: root + 'a.jpg', lyricUrl: root + 'a.lrc',
  }
  http.defaults.adapter = async () => ({
    status: 200, headers: {}, data: {
      code: 'OK', errors: [],
      data: { page: 1, pageSize: 1, total: '1', totalPages: '1', records: [track] },
    },
  })
  const { data } = await request('/blog/music')
  assert.deepEqual(data.records[0], track)
})

test('歌单首批可立即播放，并发初始化复用请求，失败后只补未完成页', async () => {
  const store = useBlogStore(createPinia())
  const pages = []
  let firstTrack
  http.defaults.adapter = async ({ url }) => {
    const { pathname, searchParams } = new URL(url, 'https://example.org')
    let data = null
    if (pathname === '/blog/configs') {
      data = []
    } else if (pathname === '/blog/statistics') {
      data = {
        articleCount: '0', categoryCount: '0', tagCount: '0',
        pageViewCount: '0', visitorCount: '0', todayPageViewCount: '0',
      }
    } else if (pathname === '/blog/music') {
      const page = Number(searchParams.get('page'))
      pages.push(page)
      if (pages.length === 2) {
        firstTrack = store.musics[0]
        throw new Error('第二页加载失败')
      }
      data = {
        page, pageSize: 100, totalPages: '2', total: '101',
        records: [{
          musicId: String(page), title: '歌曲', artist: null, coverUrl: null, lyricUrl: null, lyricType: null,
          album: page === 1 ? null : '现场版',
          audioUrl: 'https://example.org/' + page + '.mp3',
        }],
      }
    }
    return { status: 200, headers: {}, data: { code: 'OK', data, errors: [] } }
  }

  await Promise.all([store.init(), store.init()])
  assert.equal(firstTrack?.audioUrl, 'https://example.org/1.mp3')
  assert.ok(store.loadError)
  assert.deepEqual(store.musics.map((track) => track.musicId), ['1'])

  await store.init()
  assert.equal(store.loadError, '')
  assert.deepEqual(pages, [1, 2, 2])
  assert.deepEqual(store.musics.map((track) => track.musicId), ['1', '2'])
  assert.deepEqual(store.musics.map((track) => track.album), [null, '现场版'])
})

test('歌词兼容混合换行，保留空白间奏和 TXT 原文', () => {
  const lines = parseLyrics('\uFEFF[00:01]开头\r\n\r\n[00:02]\r[00:03]结尾', 'lrc')
  assert.equal(findLyricText(lines, 0), '')
  assert.equal(findLyricText(lines, 1.9), '开头')
  assert.equal(findLyricText(lines, 2), '')
  assert.equal(findLyricText(lines, 4), '结尾')
  assert.equal(parseLyrics('开头\r\n\r\n结尾', 'txt')[0].text, '开头\r\n\r\n结尾')
})

test('JSON 歌词同秒取最后一句，回退时重新定位', () => {
  const lines = parseLyrics('[{"time":2,"text":"原文"},{"time":1,"text":"开头"},{"time":2,"text":"译文"}]', 'json')
  assert.equal(findLyricText(lines, 2), '译文')
  assert.equal(findLyricText(lines, 1), '开头')
  assert.equal(findLyricText([], 0), '')
})

test('发码只提交邮箱和用途，验证码头保留前导零，未返回版本时为 null', async () => {
  const captcha = { captchaId: 'a'.repeat(43), code: '001234' }
  const body = { email: 'leaf@example.org', purpose: 'LOGIN' }
  let sent
  http.defaults.adapter = async (config) => {
    sent = config
    return { status: 200, headers: {}, data: JSON.stringify({ code: 'OK', data: null, errors: [] }) }
  }
  const result = await requestEmailCode(body, captcha)
  assert.deepEqual(result, { data: null, revision: null })
  assert.equal(sent.baseURL, '/api/v1')
  assert.equal(sent.url, '/blog/auth/email-code')
  assert.equal(sent.method, 'post')
  assert.equal(sent.withCredentials, true)
  assert.equal(sent.timeout, 15000)
  assert.equal(sent.headers.get('Accept'), 'application/json')
  assert.equal(sent.headers.get('Cache-Control'), 'no-cache')
  assert.equal(sent.headers.get('X-Captcha-Id'), captcha.captchaId)
  assert.equal(sent.headers.get('X-Captcha-Code'), captcha.code)
  assert.deepEqual(JSON.parse(sent.data), body)
})

test('恢复会话跳过旧账号，编辑资料携带当前账号和版本并保留显式清空字段', async () => {
  const user = {
    userId: '13', username: 'leaf', nickname: '叶子', email: null,
    avatar: null, intro: null, hasPassword: true,
  }
  bindSessionState(() => user.userId, assert.fail, assert.fail)
  let sent
  http.defaults.adapter = async (config) => {
    sent = config
    return { status: 200, headers: { 'X-Revision': '"v2"' }, data: { code: 'OK', data: user, errors: [] } }
  }
  await getCurrentUser({ expectedUserId: null })
  assert.equal(sent.url, '/blog/me')
  assert.equal(sent.headers.has('X-Expected-User-Id'), false)

  const result = await updateProfile({ intro: null, emailCode: undefined }, '"v1"')
  assert.equal(sent.url, '/blog/me/profile')
  assert.equal(sent.method, 'patch')
  assert.equal(sent.headers.get('X-Expected-User-Id'), user.userId)
  assert.equal(sent.headers.get('If-Revision'), '"v1"')
  assert.deepEqual(JSON.parse(sent.data), { intro: null })
  assert.equal(result.revision, '"v2"')
  await assert.rejects(updateProfile({}, 'v1'), /缺少有效编辑版本/)
})

test('文章分页保留大整数并忽略空关键词，拒绝无效记录及错误的点赞计数', async () => {
  const id = '9223372036854775807'
  const page = { page: 1, pageSize: 10, total: '0', totalPages: '0', records: [] }
  let sent
  http.defaults.adapter = async (config) => {
    sent = config
    const data = config.method === 'get' ? page : { liked: false, likeCount: 0 }
    return { status: 200, data: { code: 'OK', data, errors: [] } }
  }
  assert.deepEqual(await getArticlePage({ page: 1, authorId: id, keyword: '' }), page)
  assert.equal(sent.url, `/blog/articles?page=1&authorId=${id}`)
  page.records.push({ articleId: id })
  await assert.rejects(getArticlePage(), /数据加载异常/)
  await assert.rejects(setArticleLike(id, false), /统计数据异常/)
  assert.equal(sent.url, `/blog/articles/${id}/like`)
  assert.equal(sent.method, 'delete')
})

test('授权平台按路径段编码，认证限流由当前界面提示', async () => {
  const reports = []
  setRequestFailureHandler(error => reports.push(error))
  let sent
  http.defaults.adapter = async (config) => {
    sent = config
    return { status: 429, headers: {}, data: {} }
  }
  await assert.rejects(authorizeOAuth('a/b', 'BIND'), { status: 429 })
  assert.equal(sent.url, '/blog/auth/oauth/a%2Fb/authorize')
  assert.deepEqual(JSON.parse(sent.data), { operation: 'BIND' })
  await assert.rejects(getCaptcha(false), { status: 429 })
  assert.equal(sent.url, '/blog/auth/captcha')
  await assert.rejects(getCaptcha(true), { status: 429 })
  assert.equal(sent.url, '/blog/auth/math-captcha')
  assert.equal(reports.length, 0)
})

test('在线票据只返回已校验的票据数据', async () => {
  const body = { siteCode: 'blog', fingerprint: 'a'.repeat(32), pagePath: '/' }
  const data = { ticket: 'a'.repeat(43), expiresIn: 30 }
  http.defaults.adapter = async () => ({ status: 200, data: { code: 'OK', data, errors: [] } })
  assert.deepEqual(await getOnlineTicket(body), data)
  data.expiresIn = 60
  await assert.rejects(getOnlineTicket(body), { code: 'VALIDATION_ERROR' })
})

test('取消请求返回 AbortError，不触发全局错误', async () => {
  setRequestFailureHandler(assert.fail)
  http.defaults.adapter = async () => {
    throw Object.assign(new Error(), { code: 'ERR_CANCELED' })
  }
  await assert.rejects(request(path), { name: 'AbortError' })
  await assert.rejects(getArticlePage({}, AbortSignal.abort()), { name: 'AbortError' })
})

test('429 保留友链等待时间，表单内限流不触发全局提示', async () => {
  const reports = []
  setRequestFailureHandler(error => reports.push(error))
  http.defaults.adapter = async () => ({
    status: 429, headers: { 'retry-after': '12' }, data: { msg: '友链申请次数已达上限' },
  })
  await assert.rejects(getLinkApplication(), {
    code: 'RATE_LIMITED', retryAfter: 12, message: '友链申请次数已达上限，请等待 12 秒后重试。',
  })
  http.defaults.adapter = async () => ({ status: 429, headers: {}, data: 'busy' })
  await assert.rejects(request(path, { rateLimitInForm: true }), { retryAfter: 60 })
  assert.equal(reports.length, 0)
  await assert.rejects(request(path), { message: '请求过于频繁，请稍后重试。' })
  assert.equal(reports.length, 1)
})

for (const [status, code] of [[401, 'UNAUTHENTICATED'], [409, 'SESSION_ACCOUNT_CHANGED']]) {
  test(`${status} 只处理当前会话的错误`, async () => {
    const calls = []
    bindSessionState(() => '1', () => calls.push(401), () => calls.push(409))
    http.defaults.adapter = async () => ({ status, data: { code } })
    await assert.rejects(request(path), { status, code })
    const pending = request(path)
    invalidateSessionRequests()
    await assert.rejects(pending, { status, code })
    assert.deepEqual(calls, [status])
  })
}

test('412 和 428 分别提示合并修改和重新加载版本', async () => {
  for (const [status, message] of [
    [412, '内容已更新，请保留当前输入，重新加载详情后合并修改。'],
    [428, '缺少编辑版本，请重新加载详情后操作。'],
  ]) {
    http.defaults.adapter = async () => ({ status, data: { code: 'ERROR' } })
    await assert.rejects(request(path), { status, message })
  }
})

test('异常响应按状态上报，封禁和服务端错误始终上报', async () => {
  const reports = []
  setRequestFailureHandler(error => reports.push(error))
  for (const [status, data] of [[400, null], [200, []], [200, {}], [502, '<html>']]) {
    http.defaults.adapter = async () => ({ status, data })
    await assert.rejects(request(path), { message: `服务器返回异常（HTTP ${status}）。` })
  }
  for (const [status, code] of [[403, 'ACCESS_BLOCKED'], [500, 'ERROR']]) {
    http.defaults.adapter = async () => ({ status, data: { code } })
    await assert.rejects(request(path), { status, code })
  }
  assert.deepEqual(reports.map(error => error.code), [undefined, undefined, undefined, 'ACCESS_BLOCKED', 'ERROR'])
})

test('歌词流式读取超过 1 MiB 时立即取消流，支持正好 1 MiB 且匿名不带凭据', async () => {
  assert.equal(lyricsAdapter, 'fetch')
  assert.equal(lyricsHttp.defaults.withCredentials, false)
  assert.equal(lyricsHttp.defaults.responseType, 'stream')
  let canceled = false
  let pulled = 0
  lyricsHttp.defaults.adapter = async () => ({
    status: 200,
    data: new ReadableStream({
      pull(controller) {
        pulled += 1
        controller.enqueue(new Uint8Array(600 * 1024).fill(65))
      },
      cancel() {
        canceled = true
      },
    }, { highWaterMark: 0 }),
  })
  await assert.rejects(loadLyrics(lyricUrl, 'txt'), /歌词超过 1 MiB/)
  assert.equal(canceled, true)
  assert.equal(pulled, 2)
  lyricsHttp.defaults.adapter = async () => ({ status: 200, data: streamOf(new Uint8Array(maxBytes).fill(65)) })
  assert.equal((await loadLyrics(lyricUrl, 'txt'))[0].text.length, maxBytes)
})

test('歌词按 UTF-8 解析时间标签，区分编码错误、HTTP 错误和切歌取消', async () => {
  const bytes = new TextEncoder().encode('[00:01.25]落叶')
  lyricsHttp.defaults.adapter = async () => ({ status: 200, data: streamOf(bytes) })
  assert.deepEqual(await loadLyrics(lyricUrl, 'lrc'), [{ time: 1.25, text: '落叶' }])
  lyricsHttp.defaults.adapter = async () => ({ status: 200, data: streamOf(Uint8Array.of(255)) })
  await assert.rejects(loadLyrics(lyricUrl, 'txt'), TypeError)
  lyricsHttp.defaults.adapter = async () => ({ status: 404, data: streamOf(bytes) })
  await assert.rejects(loadLyrics(lyricUrl, 'txt'), { message: '歌词读取失败（HTTP 404）。' })
  const controller = new AbortController()
  lyricsHttp.defaults.adapter = async ({ signal }) => new Promise((_, reject) => {
    signal.addEventListener('abort', () => reject(new axios.CanceledError()), { once: true })
  })
  const pending = loadLyrics(lyricUrl, 'txt', controller.signal)
  controller.abort()
  await assert.rejects(pending, { name: 'AbortError' })
})

test('未知路由上报失败不影响错误页，且使用 fetch 适配器匿名发送', async () => {
  assert.equal(notFoundAdapter, 'fetch')
  let sent
  notFoundHttp.defaults.adapter = async config => {
    sent = config
    throw new Error('离线')
  }
  await reportNotFound('/api/v1', 'blog')
  assert.equal(sent.url, '/api/v1/blog/security/not-found')
  assert.equal(sent.method, 'post')
  assert.equal(sent.timeout, 5000)
  assert.equal(sent.withCredentials, false)
})

test('PATCH 只带变更字段，区分清空和缺失，换绑时保留六位验证码', () => {
  const original = { nickname: '叶', email: 'a@example.org', avatar: null, intro: '旧简介' }
  const form = { ...original, avatar: '', emailCode: '001234', userId: '1', updateTime: '不应发送' }
  assert.deepEqual(profileChanges(form, original), {})
  form.intro = ' '
  assert.deepEqual(profileChanges(form, original), { intro: null })
  form.email = 'B@example.org'
  assert.deepEqual(profileChanges(form, original), {
    email: 'b@example.org', emailCode: '001234', intro: null,
  })
})

test('账号变化后丢弃已完成的旧写请求，不重发，不影响公开歌单', async () => {
  let calls = 0
  bindSessionState(() => '17', assert.fail, assert.fail)
  http.defaults.adapter = async ({ headers, url }) => {
    calls += 1
    const liked = url === path
    assert.equal(headers.get('X-Expected-User-Id'), liked ? '17' : undefined)
    const data = liked ? { liked, likeCount: '2' } : { page: 1, pageSize: 10, total: '0', totalPages: '0', records: [] }
    return { status: 200, data: { code: 'OK', data, errors: [] } }
  }
  const pending = setArticleLike('1', true)
  const music = request('/blog/music')
  invalidateSessionRequests()
  await assert.rejects(pending, { code: 'SESSION_ACCOUNT_CHANGED' })
  assert.equal((await music).data.total, '0')
  assert.equal(calls, 2)
})

test('查询允许未订阅，申请和确认不接受空结果，区块失败不会替换整页', async () => {
  const reports = []
  setRequestFailureHandler(error => reports.push(error))
  const route = '/blog/me/rss-subscription'
  http.defaults.adapter = async () => ({ status: 200, data: { code: 'OK', data: null, errors: [] } })
  assert.equal((await request(route)).data, null)
  await assert.rejects(request(route, { method: 'PUT', body: { email: 'x@example.org' } }), /数据加载异常/)
  await assert.rejects(request(route + '/confirm', { method: 'POST', body: { ticket: 'ticket' } }), /数据加载异常/)
  http.defaults.adapter = async () => ({ status: 503, data: { code: 'SERVICE_UNAVAILABLE' } })
  await assert.rejects(request(route), { status: 503 })
  assert.equal(reports.length, 0)
  http.defaults.adapter = async () => ({ status: 403, data: { code: 'ACCESS_BLOCKED' } })
  await assert.rejects(request(route), { status: 403 })
  assert.equal(reports.length, 1)
})

test('读取协议拒绝缺少角色标记的旧留言、非法日期和错误的页码', async () => {
  const item = {
    messageId: '1', content: '你好', htmlContent: '你好', contentFormat: 0, status: 1,
    location: null, userAgentOs: null, userAgentBrowser: null, isSecret: 0, isOwn: false,
    createTime: '2026-01-02T10:00:00.000Z', author: { userId: '1', nickname: '叶', avatar: null },
    replyCount: '0', replyable: true, replyTarget: null, siteAuthor: false, siteAdmin: false,
  }
  const data = { page: 1, pageSize: 10, total: '1', totalPages: '1', records: [item] }
  http.defaults.adapter = async () => ({ status: 200, data: { code: 'OK', data, errors: [] } })
  assert.deepEqual((await request('/blog/messages')).data, data)
  delete item.siteAdmin
  await assert.rejects(request('/blog/messages'), /数据加载异常/)
  item.siteAdmin = false
  data.page = 0
  await assert.rejects(request('/blog/messages'), /数据加载异常/)
  data.page = 1
  item.createTime = '2026-02-30T10:00:00.000Z'
  await assert.rejects(request('/blog/messages'), /数据加载异常/)
})

test('可选模块失败保留原位错误，再次打开可以重试', async () => {
  const store = useBlogStore(createPinia())
  http.defaults.adapter = async () => ({ status: 500, data: { code: 'ERROR', msg: '社交链接失败' } })
  await store.ensureSocialLinks()
  assert.equal(store.optionalState.social.error, '社交链接失败')
  http.defaults.adapter = async () => ({ status: 200, data: { code: 'OK', data: [], errors: [] } })
  await store.ensureSocialLinks()
  assert.equal(store.optionalState.social.error, '')
  assert.deepEqual(store.socialLinks, [])
  store.$dispose()
})
