import { getOptions, request } from '../utils/request.js'

export const resource = '/admin/roles'

/**
 * 查询角色详情。
 * @param {string} id 记录ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 响应数据
 */
export function getDetail(id, signal) {
  return request(`${resource}/${id}`, { signal })
}

/**
 * 查询全部角色选项。
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object[]>} 全部选项
 */
export function getOptionsList(signal) {
  return getOptions(resource, {}, signal)
}

/**
 * 新增或更新角色。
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
 * 批量删除角色。
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据
 */
export function deleteBatch(body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}

/**
 * 更新角色权限和菜单。
 * @param {string} id 记录ID
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据
 */
export function updateGrants(id, body) {
  return request(`${resource}/${id}/grants`, { method: 'PUT', body })
}
