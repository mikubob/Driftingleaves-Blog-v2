/**
 * 简历端在线统计连接模块 - 负责一次性票据校验、WebSocket 握手、定时心跳与退避重连
 * 随页面显隐（pagehide/pageshow）和网络通断（online/offline）自动启停在线登记连接。
 */
import { isCount } from './request.js'
import { siteCode } from './tracking.js'

/**
 * 校验一次性票据的字符格式和有效期
 *
 * 确保票据为 43 位 URL 安全 Base64 字符且有效期严格为 30 秒，
 * 防止格式异常的响应被直接用于 WebSocket 握手。
 *
 * @param {unknown} data 申请票据的响应数据
 * @returns {string} 用于加入连接的一次性票据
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
  return data.ticket
}

/**
 * 根据接口来源生成不带身份参数的在线连接地址
 *
 * @param {string} apiRoot 包含站点代码的接口根路径
 * @param {Location} location 页面位置
 * @returns {string} WebSocket 地址
 */
function onlineSocketUrl(apiRoot, location) {
  const url = new URL(`${apiRoot}/ws/online`, location.href)
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:'
  return url.href
}

/**
 * 按十进制逐位核对在线总人数是否等于登录用户数加游客数
 *
 * 只处理单个数位和进位，完整计数始终保持字符串，避免超过安全整数范围后丢失精度。
 *
 * @param {string} total 服务端推送的总在线人数字符串
 * @param {string} users 服务端推送的登录用户数字符串
 * @param {string} guests 服务端推送的游客数字符串
 * @returns {boolean} 三者十进制加法关系是否一致
 */
function matchesTotal(total, users, guests) {
  // 1. 从最低位开始逐位相加并核对当前位数字与进位
  const digits = '0123456789'
  let carry = 0
  const length = Math.max(users.length, guests.length)
  for (let i = 1; i <= length; i += 1) {
    const sum = digits.indexOf(users.at(-i) ?? '0') + digits.indexOf(guests.at(-i) ?? '0') + carry
    if (total.at(-i) !== digits[sum % 10]) {
      return false
    }
    carry = sum >= 10 ? 1 : 0
  }
  // 2. 校验最高位进位与总长度是否严格吻合
  return total.length === length + carry && (!carry || total[0] === '1')
}

/**
 * 校验在线人数合计和服务器时间，保留十进制字符串精度
 *
 * 检查各项人数计数格式、加和一致性及毫秒精度 UTC 时间戳，任一项异常即抛出错误中断连接。
 *
 * @param {unknown} data 服务端推送的数据
 * @returns {void} 本站只登记在线状态，不展示人数
 */
function validateSnapshot(data) {
  if (
    !data ||
    !isCount(data.onlineCount) ||
    !isCount(data.userCount) ||
    !isCount(data.guestCount) ||
    !matchesTotal(data.onlineCount, data.userCount, data.guestCount) ||
    typeof data.serverTime !== 'string' ||
    !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/.test(data.serverTime) ||
    Number.isNaN(Date.parse(data.serverTime)) ||
    new Date(data.serverTime).toISOString() !== data.serverTime
  ) {
    throw new Error('在线状态加载异常，请稍后刷新页面重试。')
  }
}

/**
 * 读取在线统计的浏览器标识，首次建连时按需创建
 *
 * 优先复用已有跨站 Cookie；仅在允许创建的建连阶段生成随机 32 位十六进制标识并回读确认。
 *
 * @param {Window} browser 当前浏览器窗口
 * @param {boolean} [create=false] 缺失时是否写入 Cookie
 * @returns {string|undefined} 可读的标识，Cookie 不可用时返回 undefined
 */
function getOnlineBrowserId(browser, create = false) {
  const pattern = /(?:^|;\s*)dl-online-browser=([a-f0-9]{32})(?:;|$)/
  try {
    // 1. 心跳只读现有标识，避免覆盖其他站点刚写入的值
    const current = browser.document.cookie.match(pattern)?.[1]
    if (current || !create) {
      return current
    }

    // 2. 仅在配置域及其子域的 HTTPS 页面共享标识
    const { hostname, protocol } = browser.location
    const domain = (import.meta.env?.VITE_ONLINE_COOKIE_DOMAIN || '')
      .trim()
      .toLowerCase()
      .replace(/^\./, '')
    const secure = protocol === 'https:'
    const shareDomain = secure && domain && (hostname === domain || hostname.endsWith(`.${domain}`))
    // 3. 写入随机标识后重新读取，确认浏览器接受了 Cookie
    const bytes = browser.crypto.getRandomValues(new Uint8Array(16))
    const id = Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('')
    browser.document.cookie =
      `dl-online-browser=${id}; Path=/; Max-Age=31536000; SameSite=Lax` +
      (shareDomain ? `; Domain=${domain}` : '') +
      (secure ? '; Secure' : '')
    return browser.document.cookie.match(pattern)?.[1]
  } catch {
    // Cookie 不可用时沿用站内访客标识
    return undefined
  }
}

/**
 * 创建随页面和网络状态启停的在线统计连接
 *
 * 内部使用代际编号（generation）隔离过期异步回调，完整管理取票、WebSocket 加入、
 * 25 秒心跳与 10 秒超时检测、退避重连及页面离开挂起逻辑。
 *
 * @param {object} options 连接配置
 * @param {string} options.apiRoot 接口根路径
 * @param {(body: object, signal: AbortSignal) => Promise<string>} options.requestTicket 申请一次性票据
 * @param {() => {fingerprint: string, pagePath: string}} options.payload 获取本次连接的访问信息
 * @param {Window & typeof globalThis} [options.browser] 浏览器窗口
 * @returns {{start: () => void, stop: () => void}} 连接控制方法
 */
export function createOnlineConnection({ apiRoot, requestTicket, payload, browser = window }) {
  // 连接运行态、代际隔离与定时句柄状态组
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

  /**
   * 使旧连接的异步结果失效并释放连接资源
   *
   * @returns {void}
   */
  function disconnect() {
    // 1. 先使旧回调失效，再清除重连、握手和心跳计时器
    generation += 1
    browser.clearTimeout(reconnectTimer)
    browser.clearInterval(heartbeatTimer)
    browser.clearTimeout(pongTimer)
    browser.clearTimeout(joinTimer)
    reconnectTimer = undefined
    heartbeatTimer = undefined
    pongTimer = undefined
    joinTimer = undefined
    // 2. 中止取票并解除事件监听，避免主动关闭触发重连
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
  }

  /**
   * 检查页面是否允许建立在线连接
   *
   * @returns {boolean} 已启动、未挂起且网络可用时为真
   */
  function available() {
    return active && !suspended && browser.navigator.onLine !== false
  }

  /**
   * 中断当前连接并按退避间隔安排重连
   *
   * @param {number} [minimum=0] 服务端要求的最短等待毫秒数
   * @returns {void}
   */
  function retry(minimum = 0) {
    // 1. 先释放旧连接，若当前不允许连网则直接停止
    disconnect()
    if (!available()) {
      return
    }
    // 2. 按退避阶梯增加重连间隔并附加随机抖动，限流指定的等待时长优先
    const delays = [1000, 2000, 5000, 10000, 30000]
    const delay = Math.max(
      minimum,
      Math.min(30000, delays[Math.min(attempt++, 4)] + Math.random() * 250)
    )
    reconnectTimer = browser.setTimeout(connect, delay)
  }

  /**
   * 申请票据并建立连接，收到首份有效人数后启动心跳
   *
   * @returns {Promise<void>} 取票和连接事件注册流程结束
   */
  async function connect() {
    // 1. 清理上次连接，用本次编号排除迟到的响应，并限制握手时间
    if (!available()) {
      return
    }
    disconnect()
    const current = generation
    /**
     * 检查当前异步流程是否仍对应最新连接代际
     *
     * @returns {boolean} 仍属于当前有效连接时返回 true
     */
    const isCurrent = () => active && current === generation
    controller = new AbortController()
    joinTimer = browser.setTimeout(() => {
      if (isCurrent()) {
        retry()
      }
    }, 10000)
    try {
      // 2. 获取一次性票据，连接打开后只在加入消息中发送
      const browserId = getOnlineBrowserId(browser, true)
      const body = { ...payload(), browserId }
      let ticket = await requestTicket(body, controller.signal)
      if (!isCurrent()) {
        return
      }
      socket = new browser.WebSocket(onlineSocketUrl(`${apiRoot}/${siteCode}`, browser.location))

      /**
       * 发送心跳探测并等待服务端 pong 回复
       *
       * 同一时刻只等待一条心跳回复，若发现跨站 Cookie 标识变化则重新登记连接。
       *
       * @returns {void}
       */
      function heartbeat() {
        // 1. 非当前连接或已有在途心跳时直接跳过
        if (!isCurrent() || pongTimer !== undefined) {
          return
        }
        // 2. 三站首次同时打开时可能先后写入 Cookie，发现值变化后用最终值重连
        if (getOnlineBrowserId(browser) !== browserId) {
          restart()
          return
        }
        // 3. 发送 ping 消息并启动 10 秒回复超时计时器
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
      }

      socket.onopen = () => {
        if (!isCurrent()) {
          return
        }
        try {
          socket.send(JSON.stringify({ type: 'join', ticket }))
        } catch {
          // 握手期间连接可能已断开，重连时必须重新取票
          retry()
        } finally {
          ticket = undefined
        }
      }
      // 3. 检查消息结构和错误码，区分可重试错误、限流与协议错误
      socket.onmessage = (event) => {
        if (!isCurrent()) {
          return
        }
        try {
          const message = JSON.parse(event.data)
          if (
            typeof message.code !== 'string' ||
            typeof message.msg !== 'string' ||
            !Array.isArray(message.errors) ||
            !Object.hasOwn(message, 'data')
          ) {
            throw new Error('在线状态更新异常，请稍后刷新页面重试。')
          }
          if (message.type === 'error') {
            if (
              message.data !== null ||
              message.code === 'OK' ||
              message.code === 'VALIDATION_ERROR'
            ) {
              disconnect()
            } else {
              retry(message.code === 'RATE_LIMITED' ? 60000 : 0)
            }
            return
          }
          if (message.code !== 'OK') {
            throw new Error('在线状态更新异常，请稍后刷新页面重试。')
          }
          // 4. 首份有效人数确认已加入，后续推送只校验数据，不重复启动心跳
          if (message.type === 'online.count') {
            validateSnapshot(message.data)
            attempt = 0
            if (heartbeatTimer === undefined) {
              browser.clearTimeout(joinTimer)
              joinTimer = undefined
              heartbeatTimer = browser.setInterval(heartbeat, 25000)
            }
          } else if (message.type === 'pong' && pongTimer !== undefined && message.data === null) {
            browser.clearTimeout(pongTimer)
            pongTimer = undefined
          } else {
            throw new Error('未知在线消息。')
          }
        } catch {
          // 无效推送无法继续确认心跳，关闭连接且不自动重试
          disconnect()
        }
      }
      // 5. 网络故障可以重试，策略拒绝和消息过大时停止重连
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
          disconnect()
        } else {
          retry()
        }
      }
    } catch (error) {
      if (!isCurrent()) {
        return
      }
      // 6. 取票失败时按接口错误决定是否重试，限流等待时间由秒换算为毫秒
      // 匿名站点不维护登录会话，身份失效时也只需重新申请票据
      if (['UNAUTHENTICATED', 'ACCOUNT_DISABLED'].includes(error.code)) {
        retry()
        return
      }
      if (error.code === 'VALIDATION_ERROR' || [400, 403, 404, 415].includes(error.status)) {
        disconnect()
      } else {
        retry(error.status === 429 ? (error.retryAfter || 60) * 1000 : 0)
      }
    }
  }

  /**
   * 重置退避次数，在页面可用时重新取票
   *
   * @returns {void}
   */
  function restart() {
    attempt = 0
    connect()
  }

  /**
   * 页面离开时挂起连接，避免离线恢复事件提前重连
   *
   * @returns {void}
   */
  function hide() {
    suspended = true
    disconnect()
  }

  /**
   * 页面恢复时按挂起状态决定是否重连
   *
   * @param {PageTransitionEvent} event 页面显示事件
   * @returns {void}
   */
  function show(event) {
    // 首次加载触发的 pageshow 不重复建连，仅在隐藏恢复或 bfcache 还原时重连
    const shouldRestart = suspended || Boolean(event?.persisted)
    suspended = false
    if (shouldRestart) {
      restart()
    }
  }

  /**
   * 首次启动时绑定网络与页面事件，并按网络状态建连
   *
   * @returns {void}
   */
  function start() {
    // 1. 防止重复启动导致事件监听重复绑定
    if (active) {
      return
    }
    // 2. 注册网络通断和页面显隐监听后立即尝试建连
    active = true
    browser.addEventListener('offline', disconnect)
    browser.addEventListener('online', restart)
    browser.addEventListener('pagehide', hide)
    browser.addEventListener('pageshow', show)
    connect()
  }

  /**
   * 停止连接并移除页面和网络事件监听
   *
   * @returns {void}
   */
  function stop() {
    active = false
    suspended = false
    disconnect()
    browser.removeEventListener('offline', disconnect)
    browser.removeEventListener('online', restart)
    browser.removeEventListener('pagehide', hide)
    browser.removeEventListener('pageshow', show)
  }
  return { start, stop }
}
