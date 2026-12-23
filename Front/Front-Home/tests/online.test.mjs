/**
 * 在线连接测试
 * 验证过期票据、异常推送和限流后的重连，以及停止时的资源释放。
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { createOnlineConnection } from '../src/utils/online.js'

/** 只替换浏览器、网络和计时器，实际执行取票、握手和断开逻辑。 */
function setup(t) {
  const timers = new Set()
  const sockets = []
  const tickets = []
  function schedule(callback, delay) {
    callback.delay = delay
    timers.add(callback)
    return callback
  }
  const browser = Object.assign(new EventTarget(), {
    navigator: { onLine: true },
    location: new URL('https://home.example.test/'),
    document: { cookie: '' },
    crypto,
    setTimeout: schedule,
    setInterval: schedule,
    clearTimeout: (timer) => timers.delete(timer),
    clearInterval: (timer) => timers.delete(timer),
    WebSocket: class {
      constructor(url) {
        this.url = url
        sockets.push(this)
      }
      send(message) {
        this.sent = JSON.parse(message)
      }
      close() {
        this.closed = true
      }
    }
  })
  const connection = createOnlineConnection({
    apiRoot: '/api/v1',
    payload: () => ({ fingerprint: 'a'.repeat(32), pagePath: '/' }),
    requestTicket(body, signal) {
      const { promise, resolve } = Promise.withResolvers()
      tickets.push({ body, signal, resolve })
      return promise
    },
    browser
  })
  t.after(connection.stop)
  connection.start()
  return { connection, browser, timers, tickets, sockets }
}

test('重新取票丢弃迟到结果，停止后释放全部监听和定时器', async (t) => {
  const { connection, browser, timers, tickets, sockets } = setup(t)
  browser.dispatchEvent(new Event('online'))
  assert.equal(tickets[0].signal.aborted, true)
  tickets[0].resolve('expired')
  await Promise.resolve()
  assert.equal(sockets.length, 0)
  assert.match(tickets[1].body.browserId, /^[0-9a-f]{32}$/)
  assert.doesNotMatch(browser.document.cookie, /Domain=/)
  connection.stop()
  tickets[1].resolve('late')
  await Promise.resolve()
  browser.dispatchEvent(new Event('online'))
  assert.equal(tickets.length, 2)
  assert.equal(sockets.length, 0)
  assert.equal(timers.size, 0)
})

test('握手发送失败后重新取票，停止时清除重连计时器', async (t) => {
  const { tickets, sockets, timers, connection } = setup(t)
  tickets[0].resolve('first')
  await Promise.resolve()
  sockets[0].send = () => {
    throw new Error('断开连接')
  }
  sockets[0].onopen()
  assert.equal(sockets[0].closed, true)
  assert.equal(timers.size, 1)
  const [retry] = timers
  retry()
  assert.equal(tickets.length, 2)
  connection.stop()
  assert.equal(timers.size, 0)
})

test('大整数人数逐位校验，重复推送不重复启动心跳，非法合计停止连接', async (t) => {
  const { tickets, sockets, timers } = setup(t)
  tickets[0].resolve('current')
  await Promise.resolve()
  const [socket] = sockets
  assert.equal(socket.url, 'wss://home.example.test/api/v1/home/ws/online')
  socket.onopen()
  assert.deepEqual(socket.sent, { type: 'join', ticket: 'current' })
  function publish(onlineCount, userCount, guestCount) {
    const data = { onlineCount, userCount, guestCount, serverTime: '2026-12-01T00:00:00.000Z' }
    socket.onmessage({
      data: JSON.stringify({ type: 'online.count', code: 'OK', msg: '成功', errors: [], data })
    })
  }
  publish('0', '0', '0')
  publish('10000000000000000', '9999999999999999', '1')
  assert.equal(timers.size, 1)
  const [heartbeat] = timers
  assert.equal(heartbeat.delay, 25000)
  heartbeat()
  assert.deepEqual(socket.sent, { type: 'ping' })
  assert.equal(timers.size, 2)
  assert.equal([...timers][1].delay, 10000)
  socket.onmessage({
    data: JSON.stringify({ type: 'pong', code: 'OK', msg: '成功', errors: [], data: null })
  })
  assert.equal(timers.size, 1)
  publish('10000000000000001', '9999999999999999', '1')
  assert.equal(socket.closed, true)
  assert.equal(timers.size, 0)
})

test('只登记本站在线状态，限流后等待至少一分钟，页面挂起时取消重连', async (t) => {
  const { browser, timers, tickets, sockets } = setup(t)
  tickets[0].resolve('current')
  await Promise.resolve()
  const [socket] = sockets
  socket.onopen()
  socket.onmessage({
    data: JSON.stringify({
      type: 'error',
      code: 'RATE_LIMITED',
      msg: '稍后重试',
      errors: [],
      data: null
    })
  })
  assert.equal(socket.closed, true)
  assert.equal(timers.size, 1)
  assert.ok([...timers][0].delay >= 60000)
  browser.dispatchEvent(new Event('pagehide'))
  assert.equal(timers.size, 0)
  browser.dispatchEvent(new Event('online'))
  assert.equal(tickets.length, 1)
  browser.dispatchEvent(new Event('pageshow'))
  assert.equal(tickets.length, 2)
})
