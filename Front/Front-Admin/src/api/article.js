import { request } from '../utils/request.js'
import { getResourceDetail, saveResource, updateResourceStatus } from './resource.js'

export const resource = '/admin/articles'

/** 查询文章详情。 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/** 新增或更新文章。 */
export function save(id, body) {
  return saveResource(resource, id, body)
}

/** 批量修改文章状态。 */
export function updateStatus(body) {
  return updateResourceStatus(resource, body)
}

/**
 * 将文章移入回收站、还原或永久删除。
 * @param {string} operation 操作类型
 * @param {string[]} ids 待处理记录
 * @returns {Promise<Object>} 响应数据
 */
export function manageTrash(operation, ids) {
  const actions = { recycle: 'batch-recycle', restore: 'batch-restore', purge: 'batch-permanent-delete' }
  return request(`${resource}/${actions[operation]}`, { method: 'POST', body: { ids } })
}
