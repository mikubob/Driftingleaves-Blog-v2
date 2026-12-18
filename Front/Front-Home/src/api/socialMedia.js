import {
  assertResponse,
  isIcon,
  isId,
  isSocialUrl,
  textField,
  matchesFields,
  request
} from '../utils/request.js'

/**
 * 按服务端顺序获取公开社交链接。
 * @param {AbortSignal} [signal] 取消请求的信号
 * @returns {Promise<Array<{socialId: string, name: string, icon: string|null, url: string}>>} 已校验的链接列表
 */
export async function getSocialLinks(signal) {
  const data = await request('/home/social-links', { signal })
  assertResponse(
    Array.isArray(data) &&
      data.every((item) =>
        matchesFields(item, {
          socialId: isId,
          name: textField(64),
          icon: isIcon,
          url: isSocialUrl,
          sortOrder: Number.isInteger
        })
      )
  )
  return data.map(({ socialId, name, icon, url }) => ({ socialId, name, icon, url }))
}
