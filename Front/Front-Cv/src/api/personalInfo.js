import {
  assertResponse,
  textField,
  isEmail,
  isIcon,
  isId,
  isNullableWebUrl,
  isSocialUrl,
  matchesFields,
  request
} from '../utils/request.js'

const profileFields = {
  nickname: textField(64),
  tagline: textField(100, { empty: true }),
  description: textField(500, { nullable: true }),
  avatar: isNullableWebUrl,
  website: isNullableWebUrl,
  publicEmail: (value) => value === null || isEmail(value),
  githubUrl: isNullableWebUrl,
  location: textField(100, { nullable: true })
}

const socialFields = {
  socialId: isId,
  name: textField(64),
  icon: isIcon,
  url: isSocialUrl,
  sortOrder: Number.isInteger
}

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
  assertResponse(matchesFields(data, profileFields))
  // 保留完整协议校验，只将本页使用的资料放入响应式状态。
  const { nickname, tagline, avatar, website, publicEmail, githubUrl } = data
  return { nickname, tagline, avatar, website, publicEmail, githubUrl }
}

/**
 * 读取可见社交链接并校验图标和地址。
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object[]>} 按接口顺序排列的链接
 */
export async function getSocialLinks(signal) {
  const data = await request('/cv/social-links', signal)
  assertResponse(Array.isArray(data) && data.every((item) => matchesFields(item, socialFields)))
  return data.map(({ socialId, name, icon, url }) => ({ socialId, name, icon, url }))
}
