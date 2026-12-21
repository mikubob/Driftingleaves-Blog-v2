import { getOptions, request } from '../utils/request.js'

/**
 * 查询资源详情。
 * @param {string} resource 资源路径
 * @param {string} id 记录ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 响应数据
 */
export function getResourceDetail(resource, id, signal) {
  return request(`${resource}/${id}`, { signal })
}

/**
 * 新增或更新资源。
 * @param {string} resource 资源路径
 * @param {string} id 记录ID，新增时可省略
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据
 */
export function saveResource(resource, id, body) {
  if (id) {
    return request(`${resource}/${id}`, { method: 'PUT', body })
  }
  return request(resource, { method: 'POST', body })
}

/**
 * 批量删除资源。
 * @param {string} resource 资源路径
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据
 */
export function deleteResourceBatch(resource, body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}

/**
 * 批量修改资源状态。
 * @param {string} resource 资源路径
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据
 */
export function updateResourceStatus(resource, body) {
  return request(`${resource}/batch-status`, { method: 'PUT', body })
}

/**
 * 批量审核资源。
 * @param {string} resource 资源路径
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据
 */
export function reviewResourceBatch(resource, body) {
  return request(`${resource}/batch-review`, { method: 'PUT', body })
}

/**
 * 查询全部资源选项。
 * @param {string} resource 资源路径
 * @param {Object} [params] 附加筛选参数
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object[]>} 全部选项
 */
export function getResourceOptions(resource, params = {}, signal) {
  return getOptions(resource, params, signal)
}

/**
 * 创建标准增删改查资源接口，只暴露详情、保存和批量删除。
 * @param {string} resource 资源路径
 * @returns {Object} 资源接口对象
 */
function createCrudApi(resource) {
  return {
    resource,
    getDetail: (id, signal) => getResourceDetail(resource, id, signal),
    save: (id, body) => saveResource(resource, id, body),
    deleteBatch: (body) => deleteResourceBatch(resource, body),
  }
}

export const experienceApi = createCrudApi('/admin/cv/experiences')
export const skillApi = createCrudApi('/admin/cv/skills')
export const socialApi = createCrudApi('/admin/home/social-links')
export const linkApi = createCrudApi('/admin/links')
