import { getPage, request } from '../utils/request.js'

/**
 * 分页获取分类、标签或作者目录。
 * @param {string} type 列表类型
 * @param {object} params 分页或筛选条件
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 分页数据，记录总数和总页数为字符串
 */
export function getDirectoryPage(type, params, signal) {
  return getPage(`/blog/${type}`, params, signal)
}

/**
 * 按别名获取分类或标签。
 * @param {string} type 列表类型
 * @param {string} slug 路径别名
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function getTaxonomy(type, slug, signal) {
  return request(`/blog/${type}/${encodeURIComponent(slug)}`, { signal })
}

/**
 * 获取作者资料。
 * @param {string} userId 作者ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function getAuthor(userId, signal) {
  return request(`/blog/authors/${userId}`, { signal })
}
