import { getPage } from '../utils/request.js'

/**
 * 分页获取音乐列表。
 * @param {object} params 分页或筛选条件
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 分页数据，记录总数和总页数为字符串
 */
export function getMusicPage(params, signal) {
  return getPage('/blog/music', params, signal)
}
