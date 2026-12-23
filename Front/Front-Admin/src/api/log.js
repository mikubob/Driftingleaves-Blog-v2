/**
 * 操作日志接口模块 - 提供后台审计日志的详情查看、类型字典查询与批量清理接口
 * 供操作日志页面按操作类型筛选审计记录、查看请求与结果详情以及批量删除历史日志
 */
import { request } from '../utils/request.js'
import { deleteResourceBatch, getResourceDetail } from './resource.js'

/**
 * 操作日志资源基础路径
 */
export const resource = '/admin/operation-logs'

/**
 * 查询单条操作日志的完整详情
 *
 * @param {string} id 操作日志主键 ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 操作日志详情响应数据
 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/**
 * 批量删除选中的操作日志记录
 *
 * @param {Object} body 包含待删除日志 ID 列表的请求体
 * @returns {Promise<Object>} 批量删除响应数据
 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}

/**
 * 查询系统支持的全部操作日志类型枚举
 * 用于日志列表顶部的操作类型下拉筛选器
 *
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 操作类型列表响应数据
 */
export function getTypes(signal) {
  return request(`${resource}/types`, { signal })
}
