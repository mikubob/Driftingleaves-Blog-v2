import { adminArticleUrl } from './editorPreview.mjs'

/**
 * 将文章和音乐附件转为后台鉴权路径，保留可直接加载的图片地址。
 * @param {string} src 图片地址
 * @param {boolean} [allowRelative] 是否允许站内绝对路径
 * @returns {string} 可预览地址或空字符串
 */
export function imagePreviewSource(src, allowRelative = true) {
  const value = (src || '').trim()
  const path = adminArticleUrl(value).replace(
    /^(?:https?:\/\/[^/]+)?\/api\/v1\/blog\/music\/files\/([1-9]\d*)\/content$/,
    '/api/v1/admin/files/$1/content',
  )
  if (/^\/api\/v1\/admin\/(?:files\/[1-9]\d*|articles\/[1-9]\d*\/files\/[1-9]\d*)\/content$/.test(path)) {
    return path
  }
  return /^https?:\/\//i.test(value) || (allowRelative && value.startsWith('/')) ? value : ''
}
