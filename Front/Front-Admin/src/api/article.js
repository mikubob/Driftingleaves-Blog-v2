import { request } from '../utils/request.js'

export const resource = '/admin/articles'

/**
 * 查询文章详情。
 * @param {string} id 记录ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function getDetail(id, signal) {
  return request(`${resource}/${id}`, { signal })
}

/**
 * 新增或更新文章，仅更新时携带编辑版本。
 * @param {string} id 记录ID，新增时可省略
 * @param {Object} body 提交字段
 * @param {string} revision 详情返回的带引号版本，新增时可省略
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function save(id, body, revision) {
  if (id) {
    return request(`${resource}/${id}`, { method: 'PUT', body, revision })
  }
  return request(resource, { method: 'POST', body })
}

/**
 * 批量修改文章状态。
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function updateStatus(body) {
  return request(`${resource}/batch-status`, { method: 'PUT', body })
}

/**
 * 将文章移入回收站、还原或永久删除。
 * @param {string} operation 操作类型
 * @param {Object[]} items 待处理记录
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function manageTrash(operation, items) {
  const actions = { recycle: 'batch-recycle', restore: 'batch-restore', purge: 'batch-permanent-delete' }
  return request(`${resource}/${actions[operation]}`, { method: 'POST', body: { items } })
}
