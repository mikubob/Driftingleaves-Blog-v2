import { isId, request } from './request.js'

// 列表中的状态变更统一使用 PUT，删除等操作使用批量组件默认的 POST。
export const batchStatus = { path: 'batch-status', method: 'PUT' }
export const batchReview = { path: 'batch-review', method: 'PUT' }
export const batchEnable = { path: 'batch-enable', method: 'PUT' }
export const batchDisable = { path: 'batch-disable', method: 'PUT' }
export const batchBlock = { path: 'batch-block', method: 'PUT' }
export const batchUnblock = { path: 'batch-unblock', method: 'PUT' }

/**
 * 准备批量操作，只处理用户选中的记录；任一详情读取失败就停止整批操作，不改为逐条提交。
 * @param {string} resource 资源接口路径
 * @param {string} idKey 主键字段名
 * @param {Object[]} rows 记录列表
 * @param {boolean} [needsRevision] 是否逐条读取版本
 * @param {Function} [matchDetail] 核对列表行和详情的函数
 * @returns {Promise<Object>} 主键列表或带版本的记录列表
 */
export async function prepareBatch(resource, idKey, rows, needsRevision = true, matchDetail) {
  // 1. 先校验整批主键，免版本操作可直接提交主键列表。
  const ids = rows.map((row) => row[idKey])
  if (!ids.length || ids.length > 100 || !ids.every(isId) || new Set(ids).size !== ids.length) {
    throw new Error('请选择 1～100 条不重复的有效记录。')
  }
  if (!needsRevision) {
    return { ids }
  }
  // 2. 逐条核对详情和版本，任一失败都不生成提交数据。
  const items = []
  for (const row of rows) {
    const id = row[idKey]
    const { data, revision } = await request(`${resource}/${id}`)
    if (matchDetail && !matchDetail(row, data)) {
      throw new Error('所选记录已变化，请刷新列表后重试。')
    }
    if (typeof revision !== 'string' || !/^"[0-9a-f]{64}"$/.test(revision)) {
      throw new Error('未取得有效版本，请刷新列表后重试。')
    }
    items.push({ id, revision })
  }
  return { items }
}

/**
 * 编辑保存后同步单条记录状态：优先复用更新响应中的最新版本，缺失时重新读取详情版本。
 * @param {string} resource 资源接口路径
 * @param {string} idKey 主键字段名
 * @param {string} id 记录ID
 * @param {string|null} savedRevision 保存后返回的版本
 * @param {string} [path] 状态接口后缀
 * @param {Object} [body] 提交字段
 * @returns {Promise<Object>} 状态更新响应
 */
export async function syncRowStatus(resource, idKey, id, savedRevision, path = 'batch-status', body = {}) {
  const hasRevision = typeof savedRevision === 'string' && /^"[0-9a-f]{64}"$/.test(savedRevision)
  const payload = hasRevision
    ? { items: [{ id, revision: savedRevision }] }
    : await prepareBatch(resource, idKey, [{ [idKey]: id }])
  return request(`${resource}/${path}`, {
    method: 'PUT',
    body: { ...payload, ...body },
  })
}
