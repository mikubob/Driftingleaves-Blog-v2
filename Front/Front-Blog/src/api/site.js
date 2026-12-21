import { apiRoot, getPage, request } from '../utils/request.js'

export const sitemapUrl = apiRoot + '/blog/sitemap.xml'
export const rssFeedUrl = apiRoot + '/blog/rss.xml'

/**
 * 获取社交链接。
 * @param {AbortSignal} [signal] 站点数据加载取消信号
 * @returns {Promise<object>} 业务数据
 */
export function getSocialLinks(signal) {
  return request('/blog/social-links', { signal })
}

/**
 * 获取站长资料。
 * @param {AbortSignal} [signal] 站点数据加载取消信号
 * @returns {Promise<object>} 业务数据
 */
export function getSiteProfile(signal) {
  return request('/blog/profile', { signal })
}

/**
 * 获取站点统计。
 * @param {AbortSignal} [signal] 站点数据加载取消信号
 * @returns {Promise<object>} 业务数据
 */
export function getSiteStatistics(signal) {
  return request('/blog/statistics', { signal })
}

/**
 * 获取公开站点配置。
 * @param {AbortSignal} [signal] 站点数据加载取消信号
 * @returns {Promise<object>} 业务数据
 */
export function getSiteConfigs(signal) {
  return request('/blog/configs', { signal })
}

/**
 * 分页获取公开曲目的生效值，专辑 album 可为空。
 * @param {object} params 页码和每页条数
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 分页数据，记录总数和总页数为字符串
 */
export function getMusicPage(params, signal) {
  return getPage('/blog/music', params, signal)
}
