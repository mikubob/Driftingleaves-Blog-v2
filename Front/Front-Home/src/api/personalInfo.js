import {
  assertResponse, isEmail, isNullableText, isNullableWebUrl, isText, matchesFields, request,
} from '../utils/request.js'

/** 获取站长公开资料；null 表示尚未配置，邮箱仅取 publicEmail。 */
export async function getProfile(signal) {
  const data = await request('/home/profile', { signal })
  assertResponse(data === null || matchesFields(data, {
    nickname: isText,
    tagline: isText,
    description: isNullableText,
    avatar: isNullableWebUrl,
    website: isNullableWebUrl,
    publicEmail: (value) => value === null || isEmail(value),
    githubUrl: isNullableWebUrl,
    location: isNullableText,
  }))
  return data
}
