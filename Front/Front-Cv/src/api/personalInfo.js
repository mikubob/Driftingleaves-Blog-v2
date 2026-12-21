import { assertResponse, isSafeSocialUrl, isSafeUrl, request } from '../utils/request.js'

/**
 * 获取公开个人资料。
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object|null>} 未配置时返回 null
 */
export async function getProfile(signal) {
  const data = await request('/cv/profile', signal)
  if (data === null) {
    return null
  }
  assertResponse(
    typeof data === 'object' &&
      !Array.isArray(data) &&
      typeof data.nickname === 'string' &&
      data.nickname.trim().length > 0 &&
      (data.avatar == null || isSafeUrl(data.avatar)) &&
      (data.website == null || isSafeUrl(data.website)) &&
      (data.githubUrl == null || isSafeUrl(data.githubUrl))
  )
  const {
    nickname,
    tagline = '',
    avatar = null,
    website = null,
    publicEmail = null,
    githubUrl = null
  } = data
  return { nickname, tagline, avatar, website, publicEmail, githubUrl }
}

/**
 * 读取可见社交链接并校验跳转地址安全性。
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object[]>} 按接口顺序排列的链接
 */
export async function getSocialLinks(signal) {
  const data = await request('/cv/social-links', signal)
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
