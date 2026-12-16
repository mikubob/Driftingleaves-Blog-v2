/**
 * 校验一次性票据的格式和有效期。
 * @param {unknown} data 票据接口返回的数据
 * @returns {{ticket: string, expiresIn: 30}} 校验后的票据
 */
export function validateOnlineTicket(data) {
  if (
    !data ||
    typeof data.ticket !== 'string' ||
    !/^[A-Za-z0-9_-]{43}$/.test(data.ticket) ||
    data.expiresIn !== 30
  ) {
    throw Object.assign(new Error('暂时无法连接在线服务，请稍后刷新页面重试。'), {
      code: 'VALIDATION_ERROR'
    })
  }
  return data
}

/**
 * 根据站点接口地址生成不含身份参数的 WebSocket 地址。
 * @param {string} apiRoot 含站点编码的接口根路径
 * @param {Location} location 当前页面位置
 * @returns {string} 在线服务地址
 */
export function onlineSocketUrl(apiRoot, location) {
  const url = new URL(`${apiRoot}/ws/online`, location.href)
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:'
  return url.href
}

/**
 * 校验在线人数总和及服务器时间，保留十进制字符串。
 * @param {unknown} data 服务端推送的数据
 * @returns {{onlineCount: string, userCount: string, guestCount: string, serverTime: string}} 在线统计
 */
function snapshot(data) {
  const count = (value) => typeof value === 'string' && /^(0|[1-9]\d*)$/.test(value)
  if (
    !data ||
    !count(data.onlineCount) ||
    !count(data.userCount) ||
    !count(data.guestCount) ||
    BigInt(data.onlineCount) !== BigInt(data.userCount) + BigInt(data.guestCount) ||
    typeof data.serverTime !== 'string' ||
    !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/.test(data.serverTime) ||
    Number.isNaN(Date.parse(data.serverTime))
  ) {
    throw new Error('在线状态加载异常，请稍后刷新页面重试。')
  }
  return data
}

/**
 * 读取在线统计标识，首次连接时按需创建。
 * @param {Window} browser 当前窗口
 * @param {boolean} [create=false] 缺少标识时是否写入 Cookie
 * @returns {string|undefined} 浏览器标识，无法读取时返回 undefined
 */
function getOnlineBrowserId(browser, create = false) {
  const pattern = /(?:^|;\s*)dl-online-browser=([a-f0-9]{32})(?:;|$)/
  try {
    // 1. 优先复用已有标识，心跳检查只读不写。
    const current = browser.document.cookie.match(pattern)?.[1]
    if (current || !create) {
      return current
    }

    // 2. 仅在配置域及其子域的 HTTPS 页面间共享标识。
    const { hostname, protocol } = browser.location
    const domain = (import.meta.env?.VITE_ONLINE_COOKIE_DOMAIN || 'driftingleaves.xyz')
      .trim()
      .toLowerCase()
      .replace(/^\./, '')
    const secure = protocol === 'https:'
    const shareDomain = secure && (hostname === domain || hostname.endsWith(`.${domain}`))
    // 3. 写入随机标识后回读，确认浏览器接受了 Cookie。
    const bytes = browser.crypto.getRandomValues(new Uint8Array(16))
    const id = Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('')
    browser.document.cookie =
      `dl-online-browser=${id}; Path=/; Max-Age=31536000; SameSite=Lax` +
      (shareDomain ? `; Domain=${domain}` : '') +
      (secure ? '; Secure' : '')
    return browser.document.cookie.match(pattern)?.[1]
  } catch {
    // Cookie 不可用时沿用站内访客标识。
    return undefined
  }
}

/**
 * 创建在线统计连接，按页面生命周期管理票据、心跳和重连。
 * @param {object} options 连接配置
 * @param {string} options.apiRoot API 根地址
 * @param {typeof import('../api/analytics.js').getOnlineTicket} options.requestTicket 票据请求函数
 * @param {() => {fingerprint: string, siteCode: string, pagePath: string}} options.payload 获取当前访客和页面信息
 * @param {(state: {status: string, snapshot: ReturnType<typeof snapshot>|null}) => void} [options.onState] 接收连接状态
 * @param {() => void} [options.onSessionInvalid] 会话失效时的处理函数
 * @param {Window} [options.browser] 浏览器窗口
 * @returns {{start: () => void, restart: () => void, stop: () => void}} 连接控制方法
 */
export function createOnlineConnection({
  apiRoot,
  requestTicket,
  payload,
  onState = () => {},
  onSessionInvalid = () => {},
  browser = window
}) {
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

  /**
   * 通知调用方当前连接状态。
   * @param {string} status 连接状态
   * @param {ReturnType<typeof snapshot>|null} [data=null] 已校验的在线统计
   * @returns {void}
   */
  function state(status, data = null) {
    onState({ status, snapshot: data })
  }

  /**
   * 清理本轮连接，阻止旧请求和回调更新新连接。
   * @returns {void}
   */
  function disconnect() {
    // 1. 先让旧回调失效，再清除重连和心跳计时器。
    generation += 1
    browser.clearTimeout(reconnectTimer)
    browser.clearInterval(heartbeatTimer)
    browser.clearTimeout(pongTimer)
    browser.clearTimeout(joinTimer)
    reconnectTimer = heartbeatTimer = pongTimer = joinTimer = undefined
    // 2. 取消取票并解除事件绑定，避免主动关闭触发重连。
    controller?.abort()
    controller = undefined
    if (socket) {
      socket.onopen = socket.onmessage = socket.onclose = socket.onerror = null
      socket.close(1000)
      socket = undefined
    }
    joined = false
  }

  /**
   * 检查页面状态和网络是否允许连接。
   * @returns {boolean} 是否可发起连接
   */
  function available() {
    return active && !suspended && browser.navigator.onLine !== false
  }

  /**
   * 按退避间隔重连，并遵守服务端要求的最短等待时间。
   * @param {number} [minimum=0] 最短等待毫秒数
   * @returns {void}
   */
  function retry(minimum = 0) {
    disconnect()
    state('interrupted')
    if (!available()) {
      return
    }
    const delays = [1000, 2000, 5000, 10000, 30000]
    const delay = Math.max(
      minimum,
      Math.min(30000, delays[Math.min(attempt++, 4)] + Math.random() * 250)
    )
    reconnectTimer = browser.setTimeout(connect, delay)
  }

  /**
   * 遇到协议错误时终止连接，不自动重试。
   * @returns {void}
   */
  function protocolFailure() {
    disconnect()
    state('interrupted')
  }

  /**
   * 申请票据并建立连接，收到首份有效统计后启动心跳。
   * @returns {Promise<void>} 完成连接初始化或处理建连失败
   */
  async function connect() {
    if (!available()) {
      return
    }
    disconnect()
    // 1. 标记本轮连接，取票和等待首次统计共用十秒超时。
    const current = generation
    /**
     * 检查异步结果是否仍属于本轮连接。
     * @returns {boolean} 是否仍可处理结果
     */
    const isCurrent = () => active && current === generation
    controller = new AbortController()
    state('connecting')
    joinTimer = browser.setTimeout(() => {
      if (isCurrent()) {
        retry()
      }
    }, 10000)
    try {
      // 2. 每次连接重新取票，丢弃等待期间已失效的结果。
      const browserId = getOnlineBrowserId(browser, true)
      const body = { ...payload(), browserId }
      const data = await requestTicket(body, controller.signal)
      if (!isCurrent()) {
        return
      }
      // 3. 连接打开后仅在加入消息中发送一次票据。
      let ticket = data.ticket
      socket = new browser.WebSocket(
        onlineSocketUrl(`${apiRoot}/${body.siteCode}`, browser.location)
      )
      socket.onopen = () => {
        if (isCurrent()) {
          socket.send(JSON.stringify({ type: 'join', ticket }))
          ticket = undefined
        }
      }
      // 4. 校验消息格式，区分会话失效、协议错误和可重试错误。
      socket.onmessage = (event) => {
        if (!isCurrent()) {
          return
        }
        try {
          const message = JSON.parse(event.data)
          if (
            typeof message.msg !== 'string' ||
            !Array.isArray(message.errors) ||
            !Object.hasOwn(message, 'data')
          ) {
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
          // 5. 首次收到有效人数后开始心跳，后续推送只更新统计。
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
          } else if (
            message.type === 'pong' &&
            joined &&
            pongTimer !== undefined &&
            message.data === null
          ) {
            browser.clearTimeout(pongTimer)
            pongTimer = undefined
          } else {
            throw new Error('未知在线消息。')
          }
        } catch {
          protocolFailure()
        }
      }
      // 6. 网络异常安排重连，策略违规或消息过大时停止重试。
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
      // 7. 取票或创建连接失败时，按错误类型决定是否重试。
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

  /**
   * 重置重试次数并在条件允许时重新连接。
   * @returns {void}
   */
  function restart() {
    attempt = 0
    disconnect()
    if (available()) {
      connect()
    }
  }
  /**
   * 断开连接并通知调用方在线统计已中断。
   * @returns {void}
   */
  function pause() {
    disconnect()
    state('interrupted')
  }
  /**
   * 页面离开时暂停连接，等待页面恢复。
   * @returns {void}
   */
  function hide() {
    suspended = true
    pause()
  }
  /**
   * 从页面缓存恢复或重新显示时按需重连。
   * @param {PageTransitionEvent} event 页面显示事件
   * @returns {void}
   */
  function show(event) {
    // 首次加载触发的 pageshow 不重复建连，仅在隐藏恢复或 bfcache 还原时重连。
    const shouldRestart = suspended || Boolean(event?.persisted)
    suspended = false
    if (shouldRestart) {
      restart()
    }
  }
  /**
   * 注册网络和页面事件并首次连接，避免重复监听。
   * @returns {void}
   */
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
  /**
   * 停止连接并移除网络和页面监听。
   * @returns {void}
   */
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
