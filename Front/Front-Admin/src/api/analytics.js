/**
 * 统计报表接口模块 - 提供后台仪表盘多维度统计数据的并发查询接口
 * 负责汇总总览、浏览趋势、访客趋势、地域分布、文章排行与来源排行，供统计总览页面渲染图表
 */
import { queryString, request } from '../utils/request.js'

/**
 * 并发拉取仪表盘各项统计报表
 * 文章排行接口不接受 siteCode 筛选条件，因此单独裁剪参数后再发起并发请求
 *
 * @param {Object} filters 报表筛选条件（包含起始日期、结束日期及站点编码等）
 * @param {AbortSignal} [signal] 请求取消信号，用于在切换筛选条件或离开页面时中止旧请求
 * @returns {Promise<Object[]>} 按请求顺序排列的六项报表响应数据
 */
export function getDashboard(filters, signal) {
  // 1. 组装通用查询参数，并为文章排行与来源排行单独构造裁剪后的参数串
  const query = queryString(filters)
  // 文章排行没有 siteCode 参数，不能透传总览的全部筛选。
  const articleQuery = queryString({ begin: filters.begin, end: filters.end, limit: 10 })
  const refererQuery = queryString({ ...filters, limit: 10 })

  // 2. 并发拉取总览、浏览量趋势、新访客趋势、省份分布、热门文章与来源统计
  return Promise.all([
    request(`/admin/statistics/overview${query}`, { signal }),
    request(`/admin/statistics/page-views${query}`, { signal }),
    request(`/admin/statistics/visitors${query}`, { signal }),
    request(`/admin/statistics/provinces${query}`, { signal }),
    request(`/admin/statistics/articles${articleQuery}`, { signal }),
    request(`/admin/statistics/referers${refererQuery}`, { signal }),
  ])
}
