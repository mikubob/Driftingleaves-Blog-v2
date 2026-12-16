import * as authApi from '../api/auth.js'
import { reactive } from 'vue'
import { bindSessionState, invalidateSessionRequests, isId } from '../utils/request.js'
import { removeStoredSession } from '../utils/sessionStorage.mjs'
import { reloadSessionPage, syncSession } from '../utils/sessionSync.mjs'

/** 当前账号、权限和菜单在服务端核验完成后一起生效。 */
export const session = reactive({
  user: null,
  capabilities: { roleCodes: [], permissionCodes: [], dataScopes: {} },
  menus: [],
  ready: false,
})

/**
 * 清除当前页面的登录信息和权限。
 * @returns {void}
 */
export function clearSession() {
  invalidateSessionRequests()
  session.user = null
  session.capabilities = { roleCodes: [], permissionCodes: [], dataScopes: {} }
  session.menus = []
  session.ready = false
}

const notifySessionChange = syncSession('admin', recheckSession)
bindSessionState(() => session.ready ? session.user?.userId : null, clearSession, recheckSession)

/**
 * 撤销会话成功后清理当前页面，并通知其他标签页。
 * @returns {void}
 */
export function sessionRevoked() {
  clearSession()
  notifySessionChange()
}

// 启动时清理浏览器存储中的会话数据，直接打开 OAuth 完成页时也会清理。
removeStoredSession('dl-admin-session')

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
  await loadSession()
}

/**
 * 刷新后向后端核验身份和权限。
 * @returns {Promise<void>}
 */
export async function restoreSession() {
  try {
    await loadSession({ fatalFailure: true })
  } catch {
    // 未登录时继续启动，初始化阶段的网络和服务错误由请求层报告为全局异常。
  }
}

/**
 * 登录和刷新共用同一套服务端核验。
 * @param {Object} [options] 初始化失败时是否显示全局错误页
 * @returns {Promise<void>}
 */
async function loadSession({ fatalFailure = false } = {}) {
  try {
    // 1. 先从服务端取得当前账号，避免使用浏览器遗留身份。
    const me = await authApi.getCurrentUser({ expectedUserId: null, fatalFailure })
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
    session.capabilities = capabilities.data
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
  invalidateSessionRequests()
  reloadSessionPage()
}
