/**
 * 站点公开数据接口模块 - 提供博客前台站长信息、统计概览、站点配置与背景音乐的 API 封装
 * 同时导出站点地图与 RSS 订阅源的公开访问地址，供全站状态仓库与页面直接引用。
 */
import { apiRoot, getPage, request } from '../utils/request.js'

/**
 * 博客站点地图（Sitemap XML）公开访问地址
 */
export const sitemapUrl = apiRoot + '/blog/sitemap.xml'

/**
 * 博客 RSS 订阅源（XML）公开访问地址
 */
export const rssFeedUrl = apiRoot + '/blog/rss.xml'

/**
 * 获取站长公开的社交链接列表
 *
 * @param {AbortSignal} [signal] 站点数据加载取消信号
 * @returns {Promise<object>} 社交链接业务数据
 */
export function getSocialLinks(signal) {
  return request('/blog/social-links', { signal })
}

/**
 * 获取站长公开资料信息
 *
 * @param {AbortSignal} [signal] 站点数据加载取消信号
 * @returns {Promise<object>} 站长资料业务数据
 */
export function getSiteProfile(signal) {
  return request('/blog/profile', { signal })
}

/**
 * 获取站点文章、分类、访问量等汇总统计
 *
 * @param {AbortSignal} [signal] 站点数据加载取消信号
 * @returns {Promise<object>} 站点统计业务数据
 */
export function getSiteStatistics(signal) {
  return request('/blog/statistics', { signal })
}

/**
 * 获取博客前台公开站点配置项
 *
 * @param {AbortSignal} [signal] 站点数据加载取消信号
 * @returns {Promise<object>} 配置项列表业务数据
 */
export function getSiteConfigs(signal) {
  return request('/blog/configs', { signal })
}

/**
 * 分页获取公开背景音乐曲目列表
 * 服务端返回每首曲目的最终生效值，其中专辑字段 album 允许为空。
 *
 * @param {object} params 页码与每页条数等分页参数
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 分页数据，记录总数和总页数均为字符串
 */
export function getMusicPage(params, signal) {
  return getPage('/blog/music', params, signal)
}
