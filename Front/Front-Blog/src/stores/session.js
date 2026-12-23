/**
 * 博客会话管理
 * 同一页面复用身份核验请求，收到其他标签页的通知后重新向服务端核实身份。
 */
import { reactive } from 'vue'
import { bindSessionState, invalidateSessionRequests, isId } from '../utils/request.js'
import { getCurrentUser, getCapabilities } from '../api/account.js'
import { logoutAccount } from '../api/auth.js'

/**
 * 通知同源标签页重新核验会话，消息只表示会话发生变化。
 * @param {string} site 站点代号
 * @param {Function} recheck 收到通知后的核验函数
 * @returns {object} 变化通知和释放通道的方法
 */
function syncSession(site, recheck) {
  const channel = typeof globalThis.window?.BroadcastChannel === 'function'
    ? new window.BroadcastChannel('dl-' + site + '-session-changed') : null
  if (channel) {
    channel.onmessage = recheck
  }
  return {
    notify: () => channel?.postMessage(null),
    close: () => channel?.close(),
  }
}

/**
 * 重载页面以丢弃旧账号的界面和待提交内容。
 * @returns {void}
 */
function reloadSessionPage() {
  if (globalThis.window && window.location.pathname !== '/oauth/complete') {
    window.location.reload()
  }
}

const listeners = new Set()

/**
 * 仅通知当前页面的连接，不跨标签页传播会话。
 * @param {Function} listener 当前页面的会话变化回调
 * @returns {Function} 取消监听的函数
 */
export function onSessionChange(listener) {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

export const session = reactive({ user: null, permissions: [], restoreError: '' })

/**
 * 清除博客登录信息，并在从登录变为匿名时通知在线连接。
 * @returns {void}
 */
export function clearSession() {
  const hadSession = session.user !== null
  verification?.abort()
  invalidateSessionRequests()
  session.user = null
  session.permissions = []
  // 匿名状态重复收到失效响应时，不再触发立即重连。
  if (hadSession) {
    listeners.forEach((listener) => listener())
  }
}

const channel = syncSession('blog', recheckSession)

/** 应用卸载后停止身份核验和跨窗口通知。 */
export function disposeSession() {
  verification?.abort()
  channel.close()
  listeners.clear()
}
bindSessionState(() => session.user?.userId, clearSession, recheckSession)

/**
 * 撤销会话成功后清理当前页面，并通知其他标签页。
 * @returns {void}
 */
export function sessionRevoked() {
  clearSession()
  channel.notify()
}

/**
 * 检查当前登录用户是否拥有指定的博客操作权限。
 * @param {string} permission 权限码
 * @returns {boolean} 是否拥有该权限
 */
export function can(permission) {
  return session.permissions.includes(permission)
}

/**
 * 登录成功后读取真实权限，不从角色名推导前台操作资格。
 * @param {object} data 登录返回的用户及有效期
 * @returns {Promise<void>}
 */
export async function acceptSession(data) {
  if (!isId(data?.user?.userId) || !Number.isSafeInteger(data.expiresIn) || data.expiresIn <= 0) {
    throw new Error('登录响应缺少有效会话。')
  }
  invalidateSessionRequests()
  channel.notify()
  restorePromise = null
  await loadSession(data.user.userId)
  sessionRestored = true
}

let verification
let restorePromise = null
let sessionRestored = false

/**
 * 刷新后向后端核验身份和权限；并发调用复用同一请求。
 * @returns {Promise<void>} 本轮核验结束后完成
 */
export function restoreSession() {
  if (restorePromise) {
    return restorePromise
  }
  const pending = loadSession()
    .catch((failure) => {
      // 匿名访问是正常结果。网络或协议错误保留在页面上，允许手动重试。
      if (restorePromise !== pending || failure.name === 'AbortError'
        || (failure.status === 401 && failure.code === 'UNAUTHENTICATED')) {
        return
      }
      session.restoreError = failure.message
    })
    .finally(() => {
      if (restorePromise === pending) {
        sessionRestored = !session.restoreError
        restorePromise = null
      }
    })
  restorePromise = pending
  return pending
}

/**
 * 在需要登录态判断的路由（如个人中心、登录页）进入前等待首次会话恢复完成。
 * @returns {Promise<void>} 首次恢复结束后完成
 */
export function ensureSessionRestored() {
  if (sessionRestored) {
    return Promise.resolve()
  }
  return restoreSession()
}

/**
 * 登录和刷新共用同一套服务端核验。
 * @param {string|null} loginUserId 刚登录的账号，刷新时从服务端读取
 * @returns {Promise<void>}
 */
async function loadSession(loginUserId = null) {
  verification?.abort()
  const current = new AbortController()
  verification = current
  const { signal } = current
  session.restoreError = ''
  try {
    // 登录时须核对刚签发的账号，普通刷新才允许从 Cookie 识别身份。
    const me = await getCurrentUser({ expectedUserId: loginUserId, signal })
    signal.throwIfAborted()
    if (!isId(me.data?.userId)) {
      throw new Error('会话数据加载异常，请刷新页面后重试。')
    }
    if (loginUserId && me.data.userId !== loginUserId) {
      throw new Error('登录账号已变化，请重新确认。')
    }
    const capabilities = await getCapabilities(me.data.userId, signal)
    signal.throwIfAborted()
    if (!Array.isArray(capabilities.data?.permissionCodes)) {
      throw new Error('权限数据加载异常，请刷新页面后重试。')
    }
    session.user = me.data
    session.permissions = capabilities.data.permissionCodes
    listeners.forEach((listener) => listener())
  } catch (error) {
    // 被新一轮核验取代的请求不能清空新会话。
    if (!signal.aborted) {
      clearSession()
    }
    throw error
  } finally {
    if (verification === current) {
      verification = null
    }
  }
}

/**
 * 服务端撤销成功后再清除页面上的登录状态。
 * @returns {Promise<void>}
 */
export async function logout() {
  await logoutAccount()
  sessionRevoked()
}

/**
 * 账号变化后重新核验身份。
 * @returns {void}
 */
function recheckSession() {
  restorePromise = null
  clearSession()
  reloadSessionPage()
}
