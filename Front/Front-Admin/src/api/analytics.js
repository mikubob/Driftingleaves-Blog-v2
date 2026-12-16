import { queryString, request } from '../utils/request.js'

/**
 * 同时读取仪表盘各项统计。
 * @param {Object} filters 报表筛选条件
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object[]>} 按请求顺序排列的报表响应
 */
export function getDashboard(filters, signal) {
  const query = queryString(filters)
  // 文章排行没有 siteCode 参数，不能透传总览的全部筛选。
  const articleQuery = queryString({ begin: filters.begin, end: filters.end, limit: 10 })
  const refererQuery = queryString({ ...filters, limit: 10 })
  return Promise.all([
    request(`/admin/statistics/overview${query}`, { signal }),
    request(`/admin/statistics/page-views${query}`, { signal }),
    request(`/admin/statistics/visitors${query}`, { signal }),
    request(`/admin/statistics/provinces${query}`, { signal }),
    request(`/admin/statistics/articles${articleQuery}`, { signal }),
    request(`/admin/statistics/referers${refererQuery}`, { signal }),
  ])
}
