/**
 * 批量操作辅助工具模块 - 定义后台列表常用的批量接口约定、选中记录校验与单条状态同步方法
 * 配合列表页的批量工具栏和行内开关组件，统一约束批量操作条数上限、ID 合法性与去重检查
 */
import { isId, request } from './request.js'

/**
 * 列表状态变更类批量操作的接口路径与 HTTP 方法约定
 * 状态变更、审核、启停及封禁统一采用 PUT 方法，删除等操作则沿用批量组件默认的 POST 方法
 */
export const batchStatus = { path: 'batch-status', method: 'PUT' }
export const batchReview = { path: 'batch-review', method: 'PUT' }
export const batchEnable = { path: 'batch-enable', method: 'PUT' }
export const batchDisable = { path: 'batch-disable', method: 'PUT' }
export const batchBlock = { path: 'batch-block', method: 'PUT' }
export const batchUnblock = { path: 'batch-unblock', method: 'PUT' }

/**
 * 提取并校验勾选记录的主键 ID 列表，组装批量请求体
 * 批量操作直接使用列表已展示的数据，无需逐条回查详情，同时拦截空选、超 100 条、非法 ID 与重复 ID
 *
 * @param {string} idKey 记录对象上的主键字段名（如 articleId、userId、id 等）
 * @param {Object[]} rows 用户当前勾选的表格行数组
 * @returns {{ ids: string[] }} 通过校验的批量 ID 请求载荷
 */
export function prepareBatch(idKey, rows) {
  // 1. 从勾选行提取主键数组
  const ids = rows.map((row) => row[idKey])
  // 2. 校验条数必须在 1~100 之间、每一项均为合法 BIGINT 字符串且无重复
  if (!ids.length || ids.length > 100 || !ids.every(isId) || new Set(ids).size !== ids.length) {
    throw new Error('请选择 1～100 条不重复的有效记录。')
  }
  return { ids }
}

/**
 * 在编辑或资料保存后按单条记录 ID 调用对应批量状态接口同步状态
 * 失败时直接向上抛出异常且不自动重试，交由调用方决定是否提示用户刷新列表
 *
 * @param {string} resource 资源接口基础路径（如 /admin/roles）
 * @param {string} id 目标记录主键 ID
 * @param {string} path 状态子接口后缀（如 batch-status）
 * @param {Object} [body={}] 附加状态字段（如 { status: 1 }）
 * @returns {Promise<Object>} 状态更新接口响应数据
 */
export async function syncRowStatus(resource, id, path, body = {}) {
  // 1. 校验目标记录 ID 合法性
  if (!isId(id)) {
    throw new Error('记录 ID 无效。')
  }
  // 2. 组装单元素 ids 数组并发起 PUT 状态更新请求
  return request(`${resource}/${path}`, {
    method: 'PUT',
    body: { ...body, ids: [id] }
  })
}
