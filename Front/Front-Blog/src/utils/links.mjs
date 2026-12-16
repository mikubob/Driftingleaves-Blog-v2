/**
 * 检查外部链接，只允许 HTTP(S) 和相对路径；非法地址返回 undefined，使链接不可点击。
 * @param {unknown} value 待检查地址
 * @returns {string|undefined} 可访问的链接
 */
export const safeLink = (value) => {
  if (typeof value !== 'string' || !value.trim()) {
    return undefined
  }
  try {
    const url = new URL(value, 'https://local.invalid')
    return ['http:', 'https:'].includes(url.protocol) ? value : undefined
  } catch {
    return undefined
  }
}
