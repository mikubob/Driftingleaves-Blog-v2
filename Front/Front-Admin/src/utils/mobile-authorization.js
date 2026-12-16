import { isId } from './request.js'

export const mobileAuthorizationPath = '/mobile/authorize'
const storageKey = 'dl-admin-mobile-authorization'
const nonce = /^[A-Za-z0-9_-]{43}$/

/**
 * 读取或保存本次手机授权参数，登录成功后只允许返回固定授权页。
 * @param {Object} query 授权页查询参数
 * @returns {Object|null} 有效授权流程或空值
 */
export function readMobileAuthorization(query) {
  // 1. 有新查询参数时先清理旧流程，校验绑定参数后写入会话存储。
  if (query) {
    const { state, challenge, operation, userId } = query
    sessionStorage.removeItem(storageKey)
    if (typeof state !== 'string' || !nonce.test(state)) {
      return null
    }
    if (operation !== 'BIND' || !isId(userId) || challenge !== undefined) {
      return null
    }
    const flow = { state, operation, userId, expiresAt: Date.now() + 10 * 60_000 }
    sessionStorage.setItem(storageKey, JSON.stringify(flow))
    return flow
  }

  // 2. 无新参数时读取未过期的本地流程，过期后自动清理。
  const stored = sessionStorage.getItem(storageKey)
  if (!stored) {
    return null
  }
  const flow = JSON.parse(stored)
  if (flow.operation === 'BIND' && isId(flow.userId) && Date.now() < flow.expiresAt) {
    return flow
  }
  sessionStorage.removeItem(storageKey)
  return null
}

/**
 * 构造返回 Android 管理端的回调地址，绑定结果放在 fragment 中。
 * @param {Object} flow 手机授权信息
 * @param {Object} params 查询参数
 * @returns {string} 回调地址
 */
export function mobileCallback(flow, params) {
  const base = location.protocol === 'http:' && location.hostname === '127.0.0.1'
    ? 'driftingleaves-admin-dev:///mobile/complete'
    : `${location.origin}/mobile/complete`
  return `${base}#${new URLSearchParams({ state: flow.state, ...params })}`
}

/**
 * 清除本地暂存的手机授权参数。
 * @returns {void}
 */
export function clearMobileAuthorization() {
  sessionStorage.removeItem(storageKey)
}
