/**
 * 主页公开数据接口
 * 校验个人资料、社交链接和站点配置，只返回页面所需字段。
 */
import { assertResponse, isSafeSocialUrl, isSafeUrl, request } from '../utils/request.js'

/**
 * 获取主页展示的公开资料。
 * @param {AbortSignal} [signal] 取消请求的信号
 * @returns {Promise<{nickname: string, tagline: string, description: string|null, avatar: string|null}|null>} 公开资料，未配置时返回 null
 */
export async function getProfile(signal) {
  const data = await request('/home/profile', { signal })
  if (data === null) {
    return null
  }
  assertResponse(
    typeof data === 'object' &&
      !Array.isArray(data) &&
      typeof data.nickname === 'string' &&
      data.nickname.trim().length > 0 &&
      (data.avatar == null || isSafeUrl(data.avatar))
  )
  const { nickname, tagline = '', avatar = null, description = null } = data
  return { nickname, tagline, avatar, description }
}

/**
 * 按服务端顺序获取公开社交链接。
 * @param {AbortSignal} [signal] 取消请求的信号
 * @returns {Promise<Array<{socialId: string, name: string, icon: string|null, url: string}>>} 社交链接列表
 */
export async function getSocialLinks(signal) {
  const data = await request('/home/social-links', { signal })
  assertResponse(
    Array.isArray(data) &&
      data.every(
        (item) =>
          item &&
          typeof item.socialId === 'string' &&
          typeof item.name === 'string' &&
          item.name.trim().length > 0 &&
          isSafeSocialUrl(item.url)
      )
  )
  return data.map(({ socialId, name, icon = null, url }) => ({ socialId, name, icon, url }))
}

/**
 * 读取唯一公开的站点配置，仅返回主页展示字段。
 * @param {AbortSignal} [signal] 取消请求的信号
 * @returns {Promise<{title: string, description: string, icp: string, publicSecurityRecord: string, startDate: string|null}|null>} 站点配置，未配置时返回 null
 */
export async function getSiteConfig(signal) {
  const data = await request('/home/configs', { signal })
  assertResponse(Array.isArray(data) && data.length <= 1)
  if (!data.length) {
    return null
  }
  const site = data[0]?.configValue
  assertResponse(
    data[0]?.configKey === 'site' &&
      site &&
      typeof site === 'object' &&
      typeof site.title === 'string' &&
      site.title.trim().length > 0
  )
  const { title, description = '', icp = '', publicSecurityRecord = '', startDate = null } = site
  return { title, description, icp, publicSecurityRecord, startDate }
}
