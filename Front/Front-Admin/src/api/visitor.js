/**
 * 访客管理接口模块 - 提供站点访客记录的详情查看、批量删除与封禁/解封控制接口
 * 供访客管理页面审计访客来源与活跃状态，并对异常访问来源执行封禁管控
 */
import { request } from '../utils/request.js'
import { deleteResourceBatch, getResourceDetail } from './resource.js'

/**
 * 访客管理资源基础路径
 */
export const resource = '/admin/visitors'

/**
 * 查询单个访客的详细信息与访问统计
 *
 * @param {string} id 访客主键 ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 访客详情响应数据
 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/**
 * 批量删除选中的访客记录
 *
 * @param {Object} body 包含待删除访客 ID 列表的请求体
 * @returns {Promise<Object>} 批量删除响应数据
 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}

/**
 * 批量封禁选中的访客，禁止其继续访问站点接口
 *
 * @param {Object} body 包含待封禁访客 ID 列表与封禁信息的请求体
 * @returns {Promise<Object>} 封禁操作响应数据
 */
export function block(body) {
  return request(`${resource}/batch-block`, { method: 'PUT', body })
}

/**
 * 批量解除选中访客的封禁限制
 *
 * @param {Object} body 包含待解封访客 ID 列表的请求体
 * @returns {Promise<Object>} 解封操作响应数据
 */
export function unblock(body) {
  return request(`${resource}/batch-unblock`, { method: 'PUT', body })
}
