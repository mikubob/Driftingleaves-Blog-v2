import {
  assertResponse,
  textField,
  isEmail,
  isNullableWebUrl,
  matchesFields,
  request
} from '../utils/request.js'

/**
 * 获取主页展示的公开资料。
 * @param {AbortSignal} [signal] 取消请求的信号
 * @returns {Promise<{nickname: string, tagline: string, description: string|null, avatar: string|null}|null>} 已校验的数据，未配置时返回 null
 */
export async function getProfile(signal) {
  const data = await request('/home/profile', { signal })
  if (data === null) {
    return null
  }
  assertResponse(
    matchesFields(data, {
      nickname: textField(64),
      tagline: textField(100, { empty: true }),
      description: textField(500, { nullable: true }),
      avatar: isNullableWebUrl,
      website: isNullableWebUrl,
      publicEmail: (value) => value === null || isEmail(value),
      githubUrl: isNullableWebUrl,
      location: textField(100, { nullable: true })
    })
  )
  // 保留完整协议校验，只将本页使用的资料放入响应式状态。
  const { nickname, tagline, avatar, description } = data
  return { nickname, tagline, avatar, description }
}
