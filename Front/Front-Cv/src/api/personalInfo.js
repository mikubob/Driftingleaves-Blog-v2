import {
  assertResponse,
  isEmail,
  isIcon,
  isId,
  isNullableText,
  isNullableWebUrl,
  isSocialUrl,
  isText,
  matchesFields,
  request
} from '../utils/request.js'

const profileFields = {
  nickname: isText,
  tagline: isText,
  description: isNullableText,
  avatar: isNullableWebUrl,
  website: isNullableWebUrl,
  publicEmail: (value) => value === null || isEmail(value),
  githubUrl: isNullableWebUrl,
  location: isNullableText
}

const socialFields = {
  socialId: isId,
  name: isText,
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
  assertResponse(data === null || matchesFields(data, profileFields))
  return data
}

/**
 * 读取可见社交链接并校验图标和地址。
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object[]>} 按接口顺序排列的链接
 */
export async function getSocialLinks(signal) {
  const data = await request('/cv/social-links', signal)
  assertResponse(Array.isArray(data) && data.every((item) => matchesFields(item, socialFields)))
  return data
}
