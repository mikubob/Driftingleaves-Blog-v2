/**
 * 博客在线人数统计
 * 使用一次性票据建立连接，切换账号或断开连接后忽略旧连接的回调。
 */

/**
 * 连接只发送一次性票据。
 * @param {unknown} data 票据响应
 * @returns {object} 校验通过的票据
 */
export function validateOnlineTicket(data) {
  if (!data || typeof data.ticket !== 'string' || !/^[A-Za-z0-9_-]{43}$/.test(data.ticket)
    || data.expiresIn !== 30) {
    throw Object.assign(new Error('暂时无法连接在线服务，请稍后刷新页面重试。'), { code: 'VALIDATION_ERROR' })
  }
  return data
}

/**
 * 地址跟随 API 部署来源，保留 /api/v1 前缀且不包含身份参数。
 * @param {string} apiRoot 站点接口前缀
 * @param {Location} location 页面地址
 * @returns {string} 在线连接地址
 */
function onlineSocketUrl(apiRoot, location) {
  const url = new URL(`${apiRoot}/ws/online`, location.href)
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:'
  return url.href
}

/**
 * 检查在线统计数据，字段完整后才更新页面，人数始终保留十进制字符串。
 * @param {unknown} data 推送数据
 * @returns {object} 校验后的在线人数
 */
function snapshot(data) {
  const count = (value) => typeof value === 'string' && /^(0|[1-9]\d*)$/.test(value)
  if (!data || !count(data.onlineCount) || !count(data.userCount) || !count(data.guestCount)
    || BigInt(data.onlineCount) !== BigInt(data.userCount) + BigInt(data.guestCount)
    || typeof data.serverTime !== 'string' || !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/.test(data.serverTime)
    || Number.isNaN(Date.parse(data.serverTime))) {
    throw new Error('在线状态加载异常，请稍后刷新页面重试。')
  }
  return data
}

/**
 * 读取三站共用的在线浏览器标识，首次建连时按需写入 Cookie。
 * @param {Window} browser 浏览器窗口
 * @param {boolean} [create] 缺失时是否生成
 * @returns {string|undefined} 可用的浏览器标识
 */
function getOnlineBrowserId(browser, create = false) {
  const pattern = /(?:^|;\s*)dl-online-browser=([a-f0-9]{32})(?:;|$)/
  try {
    const current = browser.document.cookie.match(pattern)?.[1]
    if (current || !create) {
      return current
    }

    const { hostname, protocol } = browser.location
    // 仅在显式配置或标准 blog 子域部署下共享在线标识。
    const parent = hostname.startsWith('blog.') ? hostname.slice(5) : ''
    const domain = (import.meta.env?.VITE_ONLINE_COOKIE_DOMAIN ?? parent)
      .trim().toLowerCase().replace(/^\./, '')
    const secure = protocol === 'https:'
    const shareDomain = secure && domain.includes('.') && (hostname === domain || hostname.endsWith(`.${domain}`))
    const bytes = browser.crypto.getRandomValues(new Uint8Array(16))
    const id = Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('')
    browser.document.cookie = `dl-online-browser=${id}; Path=/; Max-Age=31536000; SameSite=Lax`
      + (shareDomain ? `; Domain=${domain}` : '') + (secure ? '; Secure' : '')
    return browser.document.cookie.match(pattern)?.[1]
  } catch {
    // Cookie 不可用时沿用站内访客标识。
    return undefined
  }
}

/**
 * 创建在线统计连接，每个布局只创建一次；切换身份、离线或卸载后忽略旧异步结果。
 * @param {object} options 接口前缀、取票函数、统计参数和状态回调
 * @returns {{start: Function, restart: Function, stop: Function}} 连接控制方法
 */
export function createOnlineConnection({ apiRoot, requestTicket, payload, onState = () => {},
  onSessionInvalid = () => {}, browser = window }) {
  let active = false
  let suspended = false
  let generation = 0
  let socket
  let controller
  let reconnectTimer
  let heartbeatTimer
  let pongTimer
  let joinTimer
  let attempt = 0
  let joined = false

  function state(status, data = null) {
    onState({ status, snapshot: data })
  }

  /**
   * 使旧回调失效，停止计时并关闭连接。
   * @returns {void}
   */
  function disconnect() {
    generation += 1
    browser.clearTimeout(reconnectTimer)
    browser.clearInterval(heartbeatTimer)
    browser.clearTimeout(pongTimer)
    browser.clearTimeout(joinTimer)
    reconnectTimer = heartbeatTimer = pongTimer = joinTimer = undefined
    controller?.abort()
    controller = undefined
    if (socket) {
      socket.onopen = socket.onmessage = socket.onclose = socket.onerror = null
      socket.close(1000)
      socket = undefined
    }
    joined = false
  }

  function available() {
    return active && !suspended && browser.navigator.onLine !== false
  }

  /**
   * 按失败次数延迟重连，并遵守服务端等待时间。
   * @param {number} [minimum] 最短等待毫秒数
   * @returns {void}
   */
  function retry(minimum = 0) {
    disconnect()
    state('interrupted')
    if (!available()) {
      return
    }
    const delays = [1000, 2000, 5000, 10000, 30000]
    const delay = Math.max(minimum, Math.min(30000, delays[Math.min(attempt++, 4)] + Math.random() * 250))
    reconnectTimer = browser.setTimeout(connect, delay)
  }

  function protocolFailure() {
    disconnect()
    state('interrupted')
  }

  /**
   * 领取一次性票据并建立在线连接。
   * @returns {Promise<void>}
   */
  async function connect() {
    // 1. 离线或页面挂起时不发起连接。
    if (!available()) {
      return
    }
    disconnect()
    // 2. 用连接代次隔离旧回调，超时后重新取票。
    const current = generation
    const isCurrent = () => active && current === generation
    controller = new AbortController()
    state('connecting')
    joinTimer = browser.setTimeout(() => {
      if (isCurrent()) {
        retry()
      }
    }, 10000)
    try {
      const browserId = getOnlineBrowserId(browser, true)
      const body = { ...payload(), browserId }
      const data = await requestTicket(body, controller.signal)
      if (!isCurrent()) {
        return
      }
      // 3. 只在握手消息中发送票据，发送后立即丢弃。
      let ticket = data.ticket
      socket = new browser.WebSocket(onlineSocketUrl(`${apiRoot}/${body.siteCode}`, browser.location))
      socket.onopen = () => {
        if (isCurrent()) {
          socket.send(JSON.stringify({ type: 'join', ticket }))
          ticket = undefined
        }
      }
      socket.onmessage = (event) => {
        if (!isCurrent()) {
          return
        }
        try {
          const message = JSON.parse(event.data)
          if (typeof message.msg !== 'string' || !Array.isArray(message.errors)
            || !Object.hasOwn(message, 'data')) {
            throw new Error('在线状态更新异常，请稍后刷新页面重试。')
          }
          if (message.type === 'error') {
            if (['UNAUTHENTICATED', 'ACCOUNT_DISABLED'].includes(message.code)) {
              onSessionInvalid()
              if (isCurrent()) {
                retry()
              }
            } else if (message.code === 'VALIDATION_ERROR') {
              protocolFailure()
            } else {
              retry(message.code === 'RATE_LIMITED' ? 60000 : 0)
            }
            return
          }
          if (message.code !== 'OK') {
            throw new Error('在线状态更新异常，请稍后刷新页面重试。')
          }
          // 4. 收到有效人数后才启动心跳，避免重复创建定时器。
          if (message.type === 'online.count') {
            const data = snapshot(message.data)
            state('live', data)
            attempt = 0
            if (!joined) {
              joined = true
              browser.clearTimeout(joinTimer)
              joinTimer = undefined
              heartbeatTimer = browser.setInterval(() => {
                if (!isCurrent() || pongTimer !== undefined) {
                  return
                }
                // 三站首次同时打开时可能先后写入 Cookie，发现值变化后用最终值重连。
                if (getOnlineBrowserId(browser) !== browserId) {
                  restart()
                  return
                }
                try {
                  socket.send(JSON.stringify({ type: 'ping' }))
                  pongTimer = browser.setTimeout(() => {
                    if (isCurrent()) {
                      retry()
                    }
                  }, 10000)
                } catch {
                  retry()
                }
              }, 25000)
            }
          } else if (message.type === 'pong' && joined && pongTimer !== undefined && message.data === null) {
            browser.clearTimeout(pongTimer)
            pongTimer = undefined
          } else {
            throw new Error('未知在线消息。')
          }
        } catch {
          protocolFailure()
        }
      }
      socket.onerror = () => {
        if (isCurrent()) {
          retry()
        }
      }
      socket.onclose = (event) => {
        if (!isCurrent()) {
          return
        }
        if ([1008, 1009].includes(event.code)) {
          protocolFailure()
        } else {
          retry()
        }
      }
    } catch (error) {
      if (!isCurrent()) {
        return
      }
      if (['UNAUTHENTICATED', 'ACCOUNT_DISABLED'].includes(error.code)) {
        onSessionInvalid()
        if (isCurrent()) {
          retry()
        }
      } else if (error.code === 'VALIDATION_ERROR' || [400, 403, 404, 415].includes(error.status)) {
        protocolFailure()
      } else {
        retry(error.status === 429 ? (error.retryAfter || 60) * 1000 : 0)
      }
    }
  }

  function restart() {
    attempt = 0
    disconnect()
    if (available()) {
      connect()
    }
  }
  function pause() {
    disconnect()
    state('interrupted')
  }
  function hide() {
    suspended = true
    pause()
  }
  function show() {
    suspended = false
    restart()
  }
  function start() {
    if (active) {
      return
    }
    active = true
    browser.addEventListener('offline', pause)
    browser.addEventListener('online', restart)
    browser.addEventListener('pagehide', hide)
    browser.addEventListener('pageshow', show)
    if (available()) {
      connect()
    } else {
      state('interrupted')
    }
  }
  function stop() {
    active = false
    disconnect()
    browser.removeEventListener('offline', pause)
    browser.removeEventListener('online', restart)
    browser.removeEventListener('pagehide', hide)
    browser.removeEventListener('pageshow', show)
  }
  return { start, restart, stop }
}
