import { apiRoot, request } from '../utils/request.js'

export const sitemapUrl = apiRoot + '/blog/sitemap.xml'
export const rssFeedUrl = apiRoot + '/blog/rss.xml'

/**
 * 获取社交链接。
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function getSocialLinks() {
  return request('/blog/social-links')
}

/**
 * 获取站长资料。
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function getSiteProfile() {
  return request('/blog/profile')
}

/**
 * 获取站点统计。
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function getSiteStatistics() {
  return request('/blog/statistics')
}

/**
 * 获取公开站点配置。
 * @returns {Promise<object>} 业务数据和可空的版本号
 */
export function getSiteConfigs() {
  return request('/blog/configs')
}
