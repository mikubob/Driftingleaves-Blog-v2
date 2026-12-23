/**
 * 邮件订阅接口模块 - 提供后台邮件订阅记录的详情查看、状态切换与批量删除接口
 * 基于通用资源接口封装，供邮件订阅管理页面维护读者订阅状态
 */
import { deleteResourceBatch, getResourceDetail, updateResourceStatus } from './resource.js'

/**
 * 邮件订阅管理资源基础路径
 */
export const resource = '/admin/subscriptions'

/**
 * 查询单条邮件订阅记录的详细信息
 *
 * @param {string} id 订阅记录主键 ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 订阅详情响应数据
 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/**
 * 批量删除选中的邮件订阅记录
 *
 * @param {Object} body 包含待删除订阅 ID 列表的请求体
 * @returns {Promise<Object>} 批量删除响应数据
 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}

/**
 * 批量修改邮件订阅记录的启用或退订状态
 *
 * @param {Object} body 包含订阅 ID 列表与目标状态的请求体
 * @returns {Promise<Object>} 状态更新响应数据
 */
export function updateStatus(body) {
  return updateResourceStatus(resource, body)
}
