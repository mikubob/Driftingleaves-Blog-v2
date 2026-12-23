/**
 * 菜单管理接口模块 - 提供后台菜单树的查询、节点详情读取、保存与批量删除接口
 * 供菜单管理页面维护导航树结构，也供角色授权弹窗拉取完整菜单树进行勾分配
 */
import { request } from '../utils/request.js'
import { deleteResourceBatch, getResourceDetail, saveResource } from './resource.js'

/**
 * 菜单管理资源基础路径
 */
export const resource = '/admin/menus'

/**
 * 查询单个菜单节点的详细信息
 *
 * @param {string} id 菜单主键 ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 菜单详情响应数据
 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/**
 * 新增菜单节点或更新已有菜单配置
 *
 * @param {string|null|undefined} id 菜单主键 ID，新增时为空
 * @param {Object} body 菜单表单提交数据
 * @returns {Promise<Object>} 保存结果响应数据
 */
export function save(id, body) {
  return saveResource(resource, id, body)
}

/**
 * 批量删除选中的菜单节点
 *
 * @param {Object} body 包含待删除菜单 ID 列表的请求体
 * @returns {Promise<Object>} 批量删除响应数据
 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}

/**
 * 查询完整的后台菜单树
 *
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 菜单树列表响应数据
 */
export function getMenus(signal) {
  return request(resource, { signal })
}
