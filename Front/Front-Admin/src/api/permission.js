/**
 * 权限管理接口模块 - 提供后台权限项的查询、全量选项拉取、保存与批量删除接口
 * 供权限管理页面维护权限码字典，同时供角色授权弹窗拉取全部可分配权限
 */
import {
  deleteResourceBatch,
  getResourceDetail,
  getResourceOptions,
  saveResource,
} from './resource.js'

/**
 * 权限管理资源基础路径
 */
export const resource = '/admin/permissions'

/**
 * 查询单个权限项的详细信息
 *
 * @param {string} id 权限主键 ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 权限详情响应数据
 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/**
 * 拉取全部权限选项列表
 * 自动翻页合并后端全部权限数据，用于角色权限勾选界面
 *
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object[]>} 全部权限记录列表
 */
export function getOptionsList(signal) {
  return getResourceOptions(resource, {}, signal)
}

/**
 * 新增权限项或更新已有权限配置
 *
 * @param {string|null|undefined} id 权限主键 ID，新增时为空
 * @param {Object} body 权限表单提交数据
 * @returns {Promise<Object>} 保存结果响应数据
 */
export function save(id, body) {
  return saveResource(resource, id, body)
}

/**
 * 批量删除选中的权限项
 *
 * @param {Object} body 包含待删除权限 ID 列表的请求体
 * @returns {Promise<Object>} 批量删除响应数据
 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}
