import {
  assertResponse, isIcon, isId, isSocialUrl, isText, matchesFields, request,
} from '../utils/request.js'

/** 查询公开社交链接，保留后端顺序和字符串id，收到响应时校验链接和图标。 */
export async function getSocialLinks(signal) {
  const data = await request('/home/social-links', { signal })
  assertResponse(Array.isArray(data) && data.every((item) => matchesFields(item, {
    socialId: isId,
    name: isText,
    icon: isIcon,
    url: isSocialUrl,
    sortOrder: Number.isInteger,
  })))
  return data
}
