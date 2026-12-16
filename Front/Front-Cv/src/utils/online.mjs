/**
 * 校验一次性票据的字符格式和有效期。
 * @param {unknown} data 申请票据的响应数据
 * @returns {{ticket: string, expiresIn: number}} 通过校验的票据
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
 * 根据接口来源生成不带身份参数的在线连接地址。
 * @param {string} apiRoot 包含站点代码的接口根路径
 * @param {Location} location 页面位置
 * @returns {string} WebSocket 地址
 */
export function onlineSocketUrl(apiRoot, location) {
  const url = new URL(`${apiRoot}/ws/online`, location.href)
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:'
  return url.href
}

/**
 * 校验在线人数合计和服务器时间，保留十进制字符串精度。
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
 * 读取在线统计的浏览器标识，首次建连时按需创建。
 * @param {Window} browser 当前浏览器窗口
 * @param {boolean} [create=false] 缺失时是否写入 Cookie
 * @returns {string|undefined} 可读的标识，Cookie 不可用时返回 undefined
 */
function getOnlineBrowserId(browser, create = false) {
  const pattern = /(?:^|;\s*)dl-online-browser=([a-f0-9]{32})(?:;|$)/
  try {
    // 1. 心跳只读现有标识，避免覆盖其他站点刚写入的值。
    const current = browser.document.cookie.match(pattern)?.[1]
    if (current || !create) {
      return current
    }

    // 2. 仅在配置域及其子域的 HTTPS 页面共享标识。
    const { hostname, protocol } = browser.location
    const domain = (import.meta.env?.VITE_ONLINE_COOKIE_DOMAIN || 'driftingleaves.xyz')
      .trim()
      .toLowerCase()
      .replace(/^\./, '')
    const secure = protocol === 'https:'
    const shareDomain = secure && (hostname === domain || hostname.endsWith(`.${domain}`))
    // 3. 写入随机标识后重新读取，确认浏览器接受了 Cookie。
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
 * 创建随页面和网络状态启停的在线统计连接。
 * @param {object} options 连接配置
 * @param {string} options.apiRoot 接口根路径
 * @param {(body: object, signal: AbortSignal) => Promise<{ticket: string}>} options.requestTicket 申请一次性票据
 * @param {() => {siteCode: string, fingerprint: string, pagePath: string}} options.payload 获取本次连接的访问信息
 * @param {(state: object) => void} [options.onState] 接收连接状态和人数
 * @param {() => void} [options.onSessionInvalid] 会话失效时通知页面
 * @param {Window & typeof globalThis} [options.browser] 浏览器窗口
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
   * 通知页面当前连接状态。
   * @param {string} status 连接状态
   * @param {object|null} [data=null] 最新在线统计
   * @returns {void}
   */
  function state(status, data = null) {
    onState({ status, snapshot: data })
  }

  /**
   * 使旧连接的异步结果失效并释放连接资源。
   * @returns {void}
   */
  function disconnect() {
    // 1. 先使旧回调失效，再清除重连、握手和心跳计时器。
    generation += 1
    browser.clearTimeout(reconnectTimer)
    browser.clearInterval(heartbeatTimer)
    browser.clearTimeout(pongTimer)
    browser.clearTimeout(joinTimer)
    reconnectTimer = undefined
    heartbeatTimer = undefined
    pongTimer = undefined
    joinTimer = undefined
    // 2. 中止取票并解除事件监听，避免主动关闭触发重连。
    controller?.abort()
    controller = undefined
    if (socket) {
      socket.onopen = null
      socket.onmessage = null
      socket.onclose = null
      socket.onerror = null
      socket.close(1000)
      socket = undefined
    }
    joined = false
  }

  /**
   * 检查页面是否允许建立在线连接。
   * @returns {boolean} 已启动、未挂起且网络可用时为真
   */
  function available() {
    return active && !suspended && browser.navigator.onLine !== false
  }

  /**
   * 中断当前连接并按退避间隔安排重连。
   * @param {number} [minimum=0] 服务端要求的最短等待毫秒数
   * @returns {void}
   */
  function retry(minimum = 0) {
    disconnect()
    state('interrupted')
    if (!available()) {
      return
    }
    // 重连间隔逐次增加并加入随机延迟，限流要求的等待时间优先。
    const delays = [1000, 2000, 5000, 10000, 30000]
    const delay = Math.max(
      minimum,
      Math.min(30000, delays[Math.min(attempt++, 4)] + Math.random() * 250)
    )
    reconnectTimer = browser.setTimeout(connect, delay)
  }

  /**
   * 遇到协议错误时断开连接，停止自动重试。
   * @returns {void}
   */
  function protocolFailure() {
    disconnect()
    state('interrupted')
  }

  /**
   * 申请票据并建立连接，收到首份有效人数后启动心跳。
   * @returns {Promise<void>} 取票和连接事件注册流程结束
   */
  async function connect() {
    // 1. 清理上次连接，用本次编号排除迟到的响应，并限制握手时间。
    if (!available()) {
      return
    }
    disconnect()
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
      // 2. 获取一次性票据，连接打开后只在加入消息中发送。
      const browserId = getOnlineBrowserId(browser, true)
      const body = { ...payload(), browserId }
      const data = await requestTicket(body, controller.signal)
      if (!isCurrent()) {
        return
      }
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
      // 3. 检查消息结构和错误码，区分会话失效、限流与协议错误。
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
          // 4. 首份有效人数确认已加入，后续推送只更新统计，不重复启动心跳。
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
      // 5. 网络故障可以重试，策略拒绝和消息过大时停止重连。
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
      // 6. 取票失败时按接口错误决定是否重试，限流等待时间由秒换算为毫秒。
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
   * 重置退避次数，在页面可用时重新取票。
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
   * 暂停连接并通知页面已中断。
   * @returns {void}
   */
  function pause() {
    disconnect()
    state('interrupted')
  }
  /**
   * 页面离开时挂起连接，避免离线恢复事件提前重连。
   * @returns {void}
   */
  function hide() {
    suspended = true
    pause()
  }
  /**
   * 页面恢复时按挂起状态决定是否重连。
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
   * 首次启动时绑定网络与页面事件，并按网络状态建连。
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
   * 停止连接并移除页面和网络事件监听。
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
