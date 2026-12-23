/**
 * 角色管理接口模块 - 提供后台角色的查询、全量选项拉取、保存、删除与权限菜单授权接口
 * 供角色管理页面维护角色配置与授权范围，同时供用户管理页面加载可分配角色列表
 */
import { request } from '../utils/request.js'
import {
  deleteResourceBatch,
  getResourceDetail,
  getResourceOptions,
  saveResource,
} from './resource.js'

/**
 * 角色管理资源基础路径
 */
export const resource = '/admin/roles'

/**
 * 查询单个角色的详细信息及已分配授权
 *
 * @param {string} id 角色主键 ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 角色详情响应数据
 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/**
 * 拉取全部角色作为下拉选择器选项
 *
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object[]>} 全部角色记录列表
 */
export function getOptionsList(signal) {
  return getResourceOptions(resource, {}, signal)
}

/**
 * 新增角色或更新已有角色的基本信息
 *
 * @param {string|null|undefined} id 角色主键 ID，新增时为空
 * @param {Object} body 角色表单提交数据
 * @returns {Promise<Object>} 保存结果响应数据
 */
export function save(id, body) {
  return saveResource(resource, id, body)
}

/**
 * 批量删除选中的角色记录
 *
 * @param {Object} body 包含待删除角色 ID 列表的请求体
 * @returns {Promise<Object>} 批量删除响应数据
 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}

/**
 * 更新指定角色关联的权限集合、数据范围与菜单集合
 *
 * @param {string} id 角色主键 ID
 * @param {Object} body 权限授权与菜单绑定请求体
 * @returns {Promise<Object>} 授权更新响应数据
 */
export function updateGrants(id, body) {
  return request(`${resource}/${id}/grants`, { method: 'PUT', body })
}
