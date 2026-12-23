/**
 * 会话与权限状态模块 - 管理当前后台登录用户信息、权限能力、菜单树及跨标签页会话同步
 * 与请求封装层联动，在登录、刷新恢复、退出及切号场景下统一完成服务端身份核验与旧请求失效处理
 */
import * as authApi from '../api/auth.js'
import { reactive } from 'vue'
import {
  bindSessionState,
  invalidateSessionRequests,
  isId,
  reportRequestFailure,
} from '../utils/request.js'

/**
 * 建立同源标签页会话变更广播通道
 * 广播载荷仅作为状态变动信号，不传递任何账号凭据或敏感信息，收到消息后由各标签页自行核验
 *
 * @param {string} site 站点标识（管理端为 admin）
 * @param {Function} recheck 收到其他标签页会话变动通知时执行的重新核验回调
 * @returns {{ notify: () => void, close: () => void }} 广播通知方法与关闭通道方法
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
 * 重新加载当前页面以彻底丢弃旧账号遗留的界面状态与未提交草稿
 * 处于 OAuth 授权完成页时跳过重载，避免打断一次性票据兑换流程
 *
 * @returns {void}
 */
export function reloadSessionPage() {
  if (globalThis.window && window.location.pathname !== '/oauth/complete') {
    window.location.reload()
  }
}

/**
 * 当前后台响应式会话状态
 * 账号资料、权限数据范围与菜单树在服务端全部核验通过后一次性写入生效，避免页面出现半初始化状态
 */
export const session = reactive({
  user: null,
  capabilities: { permissionCodes: [], dataScopes: {} },
  menus: [],
  ready: false,
})

/**
 * 立即清空当前页面的登录态、权限与菜单，并使此前发出的在途请求全部失效
 *
 * @returns {void}
 */
function clearSession() {
  invalidateSessionRequests()
  session.user = null
  session.capabilities = { permissionCodes: [], dataScopes: {} }
  session.menus = []
  session.ready = false
}

// 初始化管理端跨标签页广播通道，并将当前账号读取、登录失效及账号变化处理注册到公共请求层
const { notify: notifySessionChange, close: closeSessionChannel } = syncSession('admin', recheckSession)
export { closeSessionChannel }
bindSessionState(() => session.ready ? session.user?.userId : null, clearSession, recheckSession)

/**
 * 在服务端确认撤销会话后清理本页状态，并通知其他同源标签页同步失效
 *
 * @returns {void}
 */
export function sessionRevoked() {
  clearSession()
  notifySessionChange()
}

/**
 * 判断当前登录账号是否具备指定后台操作权限
 * 当要求全量数据范围（all = true）时，除权限码外还会核对对应数据范围是否为 ALL
 *
 * @param {string} permission 待校验的权限码
 * @param {boolean} [all=false] 是否要求同时具备 ALL 级别的数据范围
 * @returns {boolean} 是否拥有对应权限
 */
export function can(permission, all = false) {
  return (
    session.capabilities.permissionCodes.includes(permission) &&
    (!all || session.capabilities.dataScopes[permission] === 'ALL')
  )
}

/**
 * 接收登录接口返回的会话凭证并向服务端核验权限与菜单
 * 不信任前端根据角色名称推导的权限，始终以服务端返回的实时权限码和菜单树为准
 *
 * @param {Object} data 登录或 OAuth 兑换成功返回的会话数据
 * @returns {Promise<void>}
 */
export async function acceptSession(data) {
  // 1. 校验登录响应中的用户 ID 格式与会话有效期必须为正整数
  if (!isId(data?.user?.userId) || !Number.isSafeInteger(data.expiresIn) || data.expiresIn <= 0) {
    throw new Error('登录响应缺少有效会话。')
  }
  // 2. 使旧会话在途请求失效，广播通知其他标签页重验，再加载新账号完整资料与菜单
  invalidateSessionRequests()
  notifySessionChange()
  await loadSession({ loginUserId: data.user.userId })
}

/**
 * 应用启动或页面刷新时向服务端核验并恢复当前登录会话
 * 仅在服务端明确返回 401 UNAUTHENTICATED 时静默退回登录页，其余异常交由全局异常页明确提示
 *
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
 * 登录与刷新共用的服务端会话核验主流程
 * 依次拉取当前用户、权限能力与菜单树，全部校验通过后一次性激活会话；任一步失败均清空本地状态
 *
 * @param {Object} [options] 核验选项
 * @param {boolean} [options.fatalFailure=false] 遇到网络或服务端异常时是否上报为启动致命错误
 * @param {string|null} [options.loginUserId=null] 刚登录取得的账号 ID，用于校验会话归属一致
 * @returns {Promise<void>}
 */
async function loadSession({ fatalFailure = false, loginUserId = null } = {}) {
  try {
    // 1. 先向服务端查询当前真实登录用户，避免信任浏览器遗留状态
    const me = await authApi.getCurrentUser({ expectedUserId: loginUserId, fatalFailure })
    const expectedUserId = me.data?.userId
    if (!isId(expectedUserId)) {
      throw new Error('服务器返回的账号资料无效。')
    }

    // 2. 携带同一预期账号并发拉取权限能力与菜单树，防止中途切号导致权限与菜单错配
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

    // 3. 核验是否拥有后台准入权限（admin:access），通过后一次性写入响应式会话状态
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
 * 执行后台退出登录
 * 等待服务端撤销会话成功后再清理本地登录态并广播通知其他标签页
 *
 * @returns {Promise<void>}
 */
export async function logout() {
  await authApi.logout()
  sessionRevoked()
}

/**
 * 处理跨标签页切号或服务端检测到账号变化时的会话重置
 * 若当前页原本已登录则写入一次性提示标记，随后清空旧会话并重载页面核验最新身份
 *
 * @returns {void}
 */
function recheckSession() {
  // 1. 已登录页面因切号重载前记录一次性提示标记，不保留旧账号任何业务数据
  if (session.ready) {
    try {
      window.sessionStorage.setItem('dl-admin-account-changed', '1')
    } catch {
      // 存储被禁用时仍须中止旧会话。
    }
  }
  // 2. 清空本页会话并重载页面以彻底隔离旧账号上下文
  clearSession()
  reloadSessionPage()
}
