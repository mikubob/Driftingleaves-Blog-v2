import * as authApi from '../api/auth.js'
import { reactive } from 'vue'
import {
  bindSessionState,
  invalidateSessionRequests,
  isId,
  reportRequestFailure,
} from '../utils/request.js'

/**
 * 通知同源标签页重新核验会话，消息只表示会话发生变化。
 * @param {string} site 站点标识
 * @param {Function} recheck 会话变化后的核验函数
 * @returns {Object} 通知其他标签页和关闭通道的方法
 */
export function syncSession(site, recheck) {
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
export function reloadSessionPage() {
  if (globalThis.window && window.location.pathname !== '/oauth/complete') {
    window.location.reload()
  }
}

/** 当前账号、权限和菜单在服务端核验完成后一起生效。 */
export const session = reactive({
  user: null,
  capabilities: { permissionCodes: [], dataScopes: {} },
  menus: [],
  ready: false,
})

/**
 * 清除当前页面的登录信息和权限。
 * @returns {void}
 */
function clearSession() {
  invalidateSessionRequests()
  session.user = null
  session.capabilities = { permissionCodes: [], dataScopes: {} }
  session.menus = []
  session.ready = false
}

const { notify: notifySessionChange, close: closeSessionChannel } = syncSession('admin', recheckSession)
export { closeSessionChannel }
bindSessionState(() => session.ready ? session.user?.userId : null, clearSession, recheckSession)

/**
 * 撤销会话成功后清理当前页面，并通知其他标签页。
 * @returns {void}
 */
export function sessionRevoked() {
  clearSession()
  notifySessionChange()
}

/**
 * 检查后台操作权限；要求 ALL 时同时核对数据范围。
 * @param {string} permission 权限码
 * @param {boolean} [all] 是否要求全部数据权限
 * @returns {boolean} 是否具备指定权限
 */
export function can(permission, all = false) {
  return (
    session.capabilities.permissionCodes.includes(permission) &&
    (!all || session.capabilities.dataScopes[permission] === 'ALL')
  )
}

/**
 * 登录后重新读取权限与菜单，不能从角色名称推导管理员权限。
 * @param {Object} data 登录结果
 * @returns {Promise<void>}
 */
export async function acceptSession(data) {
  // 1. 确认登录响应中的账号及有效期。
  if (!isId(data?.user?.userId) || !Number.isSafeInteger(data.expiresIn) || data.expiresIn <= 0) {
    throw new Error('登录响应缺少有效会话。')
  }
  // 2. 使旧请求失效并通知其他标签页重新核验。
  invalidateSessionRequests()
  notifySessionChange()
  await loadSession({ loginUserId: data.user.userId })
}

/**
 * 刷新后向后端核验身份和权限。
 * @returns {Promise<void>}
 */
export async function restoreSession() {
  try {
    await loadSession({ fatalFailure: true })
  } catch (error) {
    // 只有未登录才能正常进入登录页。资料损坏或权限读取失败需明确显示原因。
    if (error.status !== 401 || error.code !== 'UNAUTHENTICATED') {
      reportRequestFailure(error, { fatal: true })
    }
  }
}

/**
 * 登录和刷新共用同一套服务端核验。
 * @param {Object} [options] 登录时核验刚取得的账号 ID
 * @returns {Promise<void>}
 */
async function loadSession({ fatalFailure = false, loginUserId = null } = {}) {
  try {
    // 1. 先从服务端取得当前账号，避免使用浏览器遗留身份。
    const me = await authApi.getCurrentUser({ expectedUserId: loginUserId, fatalFailure })
    const expectedUserId = me.data?.userId
    if (!isId(expectedUserId)) {
      throw new Error('服务器返回的账号资料无效。')
    }
    // 2. 两个请求携带同一账号，防止换号后混用菜单和权限。
    const [capabilities, menus] = await Promise.all([
      authApi.getCapabilities({ expectedUserId, fatalFailure }),
      authApi.getMenus({ expectedUserId, fatalFailure }),
    ])
    if (
      !Array.isArray(capabilities.data?.permissionCodes) ||
      !Array.isArray(capabilities.data?.roleCodes) ||
      !capabilities.data?.dataScopes ||
      !Array.isArray(menus.data)
    ) {
      throw new Error('登录资料或权限加载异常，请重新登录后重试。')
    }
    // 3. 确认后台访问权限后再开放页面，任一步失败均清空会话。
    if (!capabilities.data.permissionCodes.includes('admin:access')) {
      throw new Error('当前账号没有进入管理后台的权限。')
    }
    session.user = me.data
    const { permissionCodes, dataScopes } = capabilities.data
    session.capabilities = { permissionCodes, dataScopes }
    session.menus = menus.data
    session.ready = true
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
  await authApi.logout()
  sessionRevoked()
}

/**
 * 使旧请求失效并重载页面核验账号。
 * @returns {void}
 */
function recheckSession() {
  // 跨页切号会触发重载，只保留一次性提示，不保存账号或操作内容。
  if (session.ready) {
    try {
      window.sessionStorage.setItem('dl-admin-account-changed', '1')
    } catch {
      // 存储被禁用时仍须中止旧会话。
    }
  }
  clearSession()
  reloadSessionPage()
}
