import { reactive } from 'vue'
import { bindSessionState, invalidateSessionRequests, isId } from '@/utils/request.js'
import { getCurrentUser, getCapabilities } from '@/api/account.js'
import { logoutAccount } from '@/api/auth.js'
import { removeStoredSession } from '@/utils/sessionStorage.mjs'
import { reloadSessionPage, syncSession } from '@/utils/sessionSync.mjs'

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

export const session = reactive({ user: null, permissions: [] })

/**
 * 清除博客登录信息，并在从登录变为匿名时通知在线连接。
 * @returns {void}
 */
export function clearSession() {
  const hadSession = session.user !== null
  invalidateSessionRequests()
  session.user = null
  session.permissions = []
  // 匿名状态重复收到失效响应时，不再触发立即重连。
  if (hadSession) {
    listeners.forEach((listener) => listener())
  }
}

const notifySessionChange = syncSession('blog', recheckSession)
bindSessionState(() => session.user?.userId, clearSession, recheckSession)

/**
 * 撤销会话成功后清理当前页面，并通知其他标签页。
 * @returns {void}
 */
export function sessionRevoked() {
  clearSession()
  notifySessionChange()
}

// 启动时清理浏览器存储中的会话数据，直接打开 OAuth 完成页时也会清理。
removeStoredSession('dl-blog-session')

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
  notifySessionChange()
  await loadSession()
  sessionRestored = true
}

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
  restorePromise = loadSession()
    .catch(() => {
      // 未登录时继续启动，网络和服务错误由请求层报告。
    })
    .finally(() => {
      sessionRestored = true
      restorePromise = null
    })
  return restorePromise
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
 * @returns {Promise<void>}
 */
async function loadSession() {
  try {
    // 1. 不预设账号，先从服务端读取当前身份。
    const me = await getCurrentUser({ expectedUserId: null })
    const expectedUserId = me.data?.userId
    if (!isId(expectedUserId)) {
      throw new Error('服务器返回的账号资料无效。')
    }
    // 2. 用刚读到的账号核对权限，防止切换账号后混用数据。
    const capabilities = await getCapabilities(expectedUserId)
    if (!Array.isArray(capabilities.data?.permissionCodes)) {
      throw new Error('用户资料或权限加载异常，请重新登录后重试。')
    }
    // 3. 两次核验都通过后再更新页面并通知在线连接。
    session.user = me.data
    session.permissions = capabilities.data.permissionCodes
    listeners.forEach((listener) => listener())
  } catch (error) {
    clearSession()
    throw error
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
 * 账号变化后重新核验身份，邮件操作页保留内存中的票据。
 * @returns {void}
 */
function recheckSession() {
  invalidateSessionRequests()
  // 邮件页已从地址栏清除票据，重新核验身份时保留当前页的票据。
  if (globalThis.window?.location.pathname.startsWith('/subscription/')) {
    void restoreSession()
    return
  }
  reloadSessionPage()
}
