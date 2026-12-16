import { getPage, request } from '../utils/request.js'

/** 分页获取分类、标签或作者目录。 */
export function getDirectoryPage(type, params, signal) {
  return getPage(`/blog/${type}`, params, signal)
}

/** 按别名获取分类或标签。 */
export function getTaxonomy(type, slug, signal) {
  return request(`/blog/${type}/${encodeURIComponent(slug)}`, { signal })
}

/** 获取作者资料。 */
export function getAuthor(userId, signal) {
  return request(`/blog/authors/${userId}`, { signal })
}
