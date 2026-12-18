import { apiRoot, request } from '../utils/request.js'

export const sitemapUrl = apiRoot + '/blog/sitemap.xml'
export const rssFeedUrl = apiRoot + '/blog/rss.xml'

/**
 * 获取社交链接。
 * @param {AbortSignal} [signal] 站点数据加载取消信号
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function getSocialLinks(signal) {
  return request('/blog/social-links', { signal })
}

/**
 * 获取站长资料。
 * @param {AbortSignal} [signal] 站点数据加载取消信号
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function getSiteProfile(signal) {
  return request('/blog/profile', { signal })
}

/**
 * 获取站点统计。
 * @param {AbortSignal} [signal] 站点数据加载取消信号
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function getSiteStatistics(signal) {
  return request('/blog/statistics', { signal })
}

/**
 * 获取公开站点配置。
 * @param {AbortSignal} [signal] 站点数据加载取消信号
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function getSiteConfigs(signal) {
  return request('/blog/configs', { signal })
}
