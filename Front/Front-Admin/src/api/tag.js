/**
 * 标签管理接口模块 - 提供文章标签的详情查询、全量选项拉取、保存与批量删除接口
 * 供标签管理页面维护标签数据，同时供文章编辑器与筛选栏加载全部标签选项
 */
import {
  deleteResourceBatch,
  getResourceDetail,
  getResourceOptions,
  saveResource,
} from './resource.js'

/**
 * 标签管理资源基础路径
 */
export const resource = '/admin/tags'

/**
 * 查询单个标签的详细信息
 *
 * @param {string} id 标签主键 ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 标签详情响应数据
 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/**
 * 拉取全部标签作为下拉选择器选项
 * 自动翻页合并全部标签，供文章编辑页多选标签使用
 *
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object[]>} 全部标签记录列表
 */
export function getOptionsList(signal) {
  return getResourceOptions(resource, {}, signal)
}

/**
 * 新增标签或更新已有标签信息
 *
 * @param {string|null|undefined} id 标签主键 ID，新增时为空
 * @param {Object} body 标签表单提交数据
 * @returns {Promise<Object>} 保存结果响应数据
 */
export function save(id, body) {
  return saveResource(resource, id, body)
}

/**
 * 批量删除选中的标签记录
 *
 * @param {Object} body 包含待删除标签 ID 列表的请求体
 * @returns {Promise<Object>} 批量删除响应数据
 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}
