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
  request,
} from '../utils/request.js'

const profileFields = {
  nickname: isText,
  tagline: isText,
  description: isNullableText,
  avatar: isNullableWebUrl,
  website: isNullableWebUrl,
  publicEmail: (value) => value === null || isEmail(value),
  githubUrl: isNullableWebUrl,
  location: isNullableText,
}

const socialFields = {
  socialId: isId,
  name: isText,
  icon: isIcon,
  url: isSocialUrl,
  sortOrder: Number.isInteger,
}

/** 获取公开资料；null 表示管理员尚未配置。 */
export async function getProfile(signal) {
  const data = await request('/cv/profile', signal)
  assertResponse(data === null || matchesFields(data, profileFields))
  return data
}

/** 获取可见社交链接，图标只接受 URL 或本地注册键。 */
export async function getSocialLinks(signal) {
  const data = await request('/cv/social-links', signal)
  assertResponse(Array.isArray(data) && data.every((item) => matchesFields(item, socialFields)))
  return data
}
