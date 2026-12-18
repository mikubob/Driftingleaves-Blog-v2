import { getPage } from '../utils/request.js'

/**
 * 分页获取公开曲目的生效值，专辑 album 可为空。
 * @param {object} params 页码和每页条数
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 分页数据，记录总数和总页数为字符串
 */
export function getMusicPage(params, signal) {
  return getPage('/blog/music', params, signal)
}
