import {
  assertResponse,
  isEmail,
  isNullableText,
  isNullableWebUrl,
  isText,
  matchesFields,
  request
} from '../utils/request.js'

/**
 * 获取站长公开资料，邮箱只读取 publicEmail。
 * @param {AbortSignal} [signal] 取消请求的信号
 * @returns {Promise<{nickname: string, tagline: string, description: string|null, avatar: string|null, website: string|null, publicEmail: string|null, githubUrl: string|null, location: string|null}|null>} 已校验的数据，未配置时返回 null
 */
export async function getProfile(signal) {
  const data = await request('/home/profile', { signal })
  assertResponse(
    data === null ||
      matchesFields(data, {
        nickname: isText,
        tagline: isText,
        description: isNullableText,
        avatar: isNullableWebUrl,
        website: isNullableWebUrl,
        publicEmail: (value) => value === null || isEmail(value),
        githubUrl: isNullableWebUrl,
        location: isNullableText
      })
  )
  return data
}
