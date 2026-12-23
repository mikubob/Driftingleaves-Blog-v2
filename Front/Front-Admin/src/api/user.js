/**
 * 用户管理接口模块 - 提供后台用户的详情查询、启用用户选项拉取、保存、删除与角色分配接口
 * 供用户管理页面维护账号资料与角色归属，也供文章筛选等场景加载启用状态的作者列表
 */
import { request } from '../utils/request.js'
import {
  deleteResourceBatch,
  getResourceDetail,
  getResourceOptions,
  saveResource,
} from './resource.js'

/**
 * 用户管理资源基础路径
 */
export const resource = '/admin/users'

/**
 * 查询单个用户的详细信息与角色关联
 *
 * @param {string} id 用户主键 ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 用户详情响应数据
 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/**
 * 拉取全部处于启用状态的用户选项
 * 默认附加 status=1 筛选条件，过滤掉已禁用账号
 *
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object[]>} 全部启用用户记录列表
 */
export function getOptionsList(signal) {
  return getResourceOptions(resource, { status: 1 }, signal)
}

/**
 * 新增用户账号或更新已有用户的基本信息
 *
 * @param {string|null|undefined} id 用户主键 ID，新增时为空
 * @param {Object} body 用户表单提交数据
 * @returns {Promise<Object>} 保存结果响应数据
 */
export function save(id, body) {
  return saveResource(resource, id, body)
}

/**
 * 批量删除选中的用户记录
 *
 * @param {Object} body 包含待删除用户 ID 列表的请求体
 * @returns {Promise<Object>} 批量删除响应数据
 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}

/**
 * 为指定用户重新分配角色列表
 *
 * @param {string} id 用户主键 ID
 * @param {Object} body 包含角色 ID 列表的请求体
 * @returns {Promise<Object>} 角色更新响应数据
 */
export function updateRoles(id, body) {
  return request(`${resource}/${id}/roles`, { method: 'PUT', body })
}
