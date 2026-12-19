import { request } from '../utils/request.js'

export const resource = '/admin/music'
export const overrideFields = ['TITLE', 'ARTIST', 'ALBUM', 'DURATION', 'COVER', 'LYRIC']

/**
 * 查询曲目详情，保留专辑、站内音频 ID、覆盖项。
 * @param {string} id 记录ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 响应数据
 */
export function getDetail(id, signal) {
  return request(`${resource}/${id}`, { signal })
}

/**
 * 提交曲目资料和覆盖项。
 * @param {string} id 记录ID，新增时可省略
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据
 */
export function save(id, body) {
  if (id) {
    return request(`${resource}/${id}`, { method: 'PUT', body })
  }
  return request(resource, { method: 'POST', body })
}

/**
 * 批量删除音乐。
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据
 */
export function deleteBatch(body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}
