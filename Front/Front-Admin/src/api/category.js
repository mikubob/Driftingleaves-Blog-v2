/**
 * 分类管理接口模块 - 提供文章分类的查询、选项拉取、保存、批量删除与状态切换接口
 * 供分类管理页面维护分类数据，同时供文章编辑器与筛选栏加载全部分类下拉选项
 */
import {
  deleteResourceBatch,
  getResourceDetail,
  getResourceOptions,
  saveResource,
  updateResourceStatus,
} from './resource.js'

/**
 * 分类管理资源基础路径
 */
export const resource = '/admin/categories'

/**
 * 查询单个分类的详细信息
 *
 * @param {string} id 分类主键 ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 分类详情响应数据
 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/**
 * 拉取全部分类作为下拉选择器选项
 * 内部会自动翻页合并全部记录，避免分类较多时选项被截断
 *
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object[]>} 全部分类记录列表
 */
export function getOptionsList(signal) {
  return getResourceOptions(resource, {}, signal)
}

/**
 * 新增分类或更新已有分类信息
 *
 * @param {string|null|undefined} id 分类主键 ID，新增时为空
 * @param {Object} body 分类表单提交数据
 * @returns {Promise<Object>} 保存结果响应数据
 */
export function save(id, body) {
  return saveResource(resource, id, body)
}

/**
 * 批量删除选中的分类记录
 *
 * @param {Object} body 包含待删除分类 ID 列表的请求体
 * @returns {Promise<Object>} 批量删除响应数据
 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}

/**
 * 批量修改分类的启用或禁用状态
 *
 * @param {Object} body 包含分类 ID 列表与目标状态的请求体
 * @returns {Promise<Object>} 状态更新响应数据
 */
export function updateStatus(body) {
  return updateResourceStatus(resource, body)
}
