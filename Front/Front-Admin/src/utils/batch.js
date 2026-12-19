import { isId, request } from './request.js'

// 列表中的状态变更统一使用 PUT，删除等操作使用批量组件默认的 POST。
export const batchStatus = { path: 'batch-status', method: 'PUT' }
export const batchReview = { path: 'batch-review', method: 'PUT' }
export const batchEnable = { path: 'batch-enable', method: 'PUT' }
export const batchDisable = { path: 'batch-disable', method: 'PUT' }
export const batchBlock = { path: 'batch-block', method: 'PUT' }
export const batchUnblock = { path: 'batch-unblock', method: 'PUT' }

/** 校验所选 ID，批量操作直接使用列表数据。 */
export function prepareBatch(idKey, rows) {
  const ids = rows.map((row) => row[idKey])
  if (!ids.length || ids.length > 100 || !ids.every(isId) || new Set(ids).size !== ids.length) {
    throw new Error('请选择 1～100 条不重复的有效记录。')
  }
  return { ids }
}

/**
 * 资料保存成功后按记录 ID 更新状态。
 * @param {string} resource 资源接口路径
 * @param {string} id 记录 ID
 * @param {string} path 状态接口后缀
 * @param {Object} [body] 状态字段
 * @returns {Promise<Object>} 状态更新响应
 */
export async function syncRowStatus(resource, id, path, body = {}) {
  if (!isId(id)) {
    throw new Error('记录 ID 无效。')
  }
  return request(`${resource}/${path}`, {
    method: 'PUT',
    body: { ...body, ids: [id] }
  })
}
