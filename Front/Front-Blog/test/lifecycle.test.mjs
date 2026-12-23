/**
 * 博客异步状态测试
 * 验证并发恢复、切换账号和重开弹窗时迟到的响应不会覆盖当前状态。
 */
import assert from 'node:assert/strict'
import { afterEach, test } from 'node:test'
import { effectScope, nextTick, ref } from 'vue'
import { getEventListeners } from 'node:events'
import { setImmediate as settle } from 'node:timers/promises'
import { acceptSession, clearSession, ensureSessionRestored, restoreSession, session } from '../src/stores/session.js'
import { http } from '../src/utils/request.js'
import { useOAuthPopup } from '../src/composables/useOAuthPopup.js'
import { useResource } from '../src/composables/useResource.js'
import { installBlogMotion } from '../src/utils/motion.js'

const adapter = http.defaults.adapter
const user = {
  userId: '9223372036854775807', username: 'leaf', nickname: '叶子', email: null,
  avatar: null, intro: null, hasPassword: true,
}
const ok = data => ({ status: 200, headers: {}, data: { code: 'OK', data, errors: [] } })
const authorization = ok({ authorizationUrl: 'https://example.org/login', expiresIn: 300 })

afterEach(() => {
  clearSession()
  http.defaults.adapter = adapter
  delete globalThis.window
  delete globalThis.document
})

test('并发恢复共用同一轮核验，匿名 401 不报错，服务和协议异常可重试', async () => {
  let calls = 0
  http.defaults.adapter = async () => {
    calls += 1
    return { status: 401, data: { code: 'UNAUTHENTICATED' } }
  }
  await Promise.all([restoreSession(), restoreSession()])
  await ensureSessionRestored()
  assert.equal(calls, 1)
  assert.equal(session.restoreError, '')
  http.defaults.adapter = async () => ({ status: 500, data: { code: 'ERROR', msg: '读取失败' } })
  await restoreSession()
  assert.equal(session.restoreError, '读取失败')
  http.defaults.adapter = async () => ok({})
  await ensureSessionRestored()
  assert.match(session.restoreError, /数据加载异常/)
  http.defaults.adapter = async ({ url }) => ok(url === '/blog/me' ? user : { permissionCodes: ['read'] })
  await ensureSessionRestored()
  assert.equal(session.restoreError, '')
  assert.equal(session.user.userId, user.userId)
})

test('旧权限查询晚于新登录返回时，不能恢复旧账号或清空新权限', async () => {
  const permission = Promise.withResolvers()
  let oldSignal
  http.defaults.adapter = async ({ url, signal, headers }) => {
    const id = headers.get('X-Expected-User-Id')
    if (url === '/blog/me') {
      return ok({ ...user, userId: id ?? '1' })
    }
    if (id === '1') {
      oldSignal = signal
      return permission.promise
    }
    assert.equal(id, user.userId)
    return ok({ permissionCodes: ['new'] })
  }
  const pending = restoreSession()
  await settle()
  await acceptSession({ user, expiresIn: 259200 })
  assert.ok(oldSignal.aborted)
  permission.resolve(ok({ permissionCodes: ['old'] }))
  await pending
  assert.equal(session.user.userId, user.userId)
  assert.deepEqual(session.permissions, ['new'])
  assert.equal(session.restoreError, '')
})

test('登录响应与当前身份不符时停止取权，退出会话后忽略未完成的恢复', async () => {
  let requests = 0
  http.defaults.adapter = async () => {
    requests += 1
    return ok({ ...user, userId: '2' })
  }
  await assert.rejects(acceptSession({ user, expiresIn: 259200 }), /账号已变化/)
  assert.equal(requests, 1)
  const pending = restoreSession()
  clearSession()
  await pending
  assert.equal(session.user, null)
  assert.deepEqual(session.permissions, [])
})

test('关闭和重开订阅弹窗丢弃旧响应，卸载后禁止重新加载', async () => {
  const scope = effectScope()
  const visible = ref(true)
  const reads = []
  const resource = scope.run(() => useResource(visible, (signal) => {
    if (!visible.value) {
      return null
    }
    const pending = Promise.withResolvers()
    reads.push({ signal, ...pending })
    return pending.promise
  }))
  visible.value = false
  await nextTick()
  assert.ok(reads[0].signal.aborted)
  visible.value = true
  await nextTick()
  reads[1].resolve({ status: 1 })
  reads[0].reject(new Error('旧请求失败'))
  await settle()
  assert.equal(resource.data.status, 1)
  assert.equal(resource.error, '')
  const reload = resource.reload()
  scope.stop()
  assert.ok(reads[2].signal.aborted)
  reads[2].resolve({ status: 2 })
  await reload
  await resource.reload()
  assert.equal(reads.length, 3)
  assert.equal(resource.data, null)
})

function popupFixture() {
  const browser = new EventTarget()
  const popup = {
    closed: false,
    close() { this.closed = true },
    location: { replace(url) { this.href = url } },
  }
  const timers = new Set()
  globalThis.window = Object.assign(browser, {
    open: () => popup,
    location: { origin: 'https://blog.example.org' },
    setInterval(fn) {
      timers.add(fn)
      return fn
    },
    clearInterval(fn) { timers.delete(fn) },
  })
  const scope = effectScope()
  const flow = scope.run(useOAuthPopup)
  function send(source, origin) {
    const data = { type: 'dl-blog-oauth-login', ticket: 'a'.repeat(43) }
    browser.dispatchEvent(Object.assign(new Event('message'), { source, origin, data }))
  }
  return { scope, flow, popup, timers, send }
}

test('授权地址返回前关闭弹窗，取消请求且不跳转、无残留轮询', async () => {
  const { scope, flow, popup, timers } = popupFixture()
  const pending = Promise.withResolvers()
  let signal
  http.defaults.adapter = async config => {
    signal = config.signal
    return pending.promise
  }
  const result = flow.open('github', 'LOGIN')
  popup.close()
  timers.forEach(fn => fn())
  assert.ok(signal.aborted)
  pending.resolve(authorization)
  assert.equal(await result, undefined)
  assert.equal(popup.location.href, undefined)
  assert.equal(timers.size, 0)
  scope.stop()
})

test('弹窗只接受同源、同窗口的首张票据，正常兑换后移除监听', async () => {
  const { scope, flow, popup, timers, send } = popupFixture()
  let exchanges = 0
  const login = { operation: 'LOGIN', session: { user, expiresIn: 259200 } }
  http.defaults.adapter = async ({ url }) => {
    if (url.endsWith('/authorize')) {
      return authorization
    }
    exchanges += 1
    return ok(login)
  }
  const result = flow.open('github', 'LOGIN')
  await settle()
  assert.equal(popup.location.href, 'https://example.org/login')
  send({}, window.location.origin)
  send(popup, 'https://other.example.org')
  await settle()
  assert.equal(exchanges, 0)
  send(popup, window.location.origin)
  send(popup, window.location.origin)
  assert.deepEqual(await result, login)
  assert.equal(exchanges, 1)
  assert.equal(timers.size, 0)
  assert.equal(getEventListeners(window, 'message').length, 0)
  scope.stop()
})

test('卸载时取消正在兑换的绑定票据，不回写成功', async () => {
  const { scope, flow, popup, timers, send } = popupFixture()
  const pending = Promise.withResolvers()
  let signal
  http.defaults.adapter = async config => {
    if (config.url.endsWith('/authorize')) {
      return authorization
    }
    signal = config.signal
    return pending.promise
  }
  const result = flow.open('github', 'BIND')
  await settle()
  send(popup, window.location.origin)
  await settle()
  scope.stop()
  assert.ok(signal.aborted)
  pending.resolve(ok({ operation: 'BIND', binding: { source: 'github', createTime: '2026-10-30T02:00:00.000Z' } }))
  assert.equal(await result, undefined)
  assert.equal(timers.size, 0)
  assert.equal(getEventListeners(window, 'message').length, 0)
})

test('全局动效释放所有页面监听', () => {
  globalThis.window = new EventTarget()
  globalThis.document = new EventTarget()
  const dispose = installBlogMotion()
  assert.equal(getEventListeners(document, 'pointerdown').length, 1)
  dispose()
  for (const event of ['pointerdown', 'pointerup', 'pointercancel', 'click']) {
    assert.equal(getEventListeners(document, event).length, 0)
  }
  assert.equal(getEventListeners(window, 'blur').length, 0)
})
