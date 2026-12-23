/**
 * 评论管理接口模块 - 提供后台评论的详情查看、批量审核与批量删除接口
 * 基于通用资源接口封装，供评论管理页面查看访客评论并执行审核流转
 */
import { deleteResourceBatch, getResourceDetail, reviewResourceBatch } from './resource.js'

/**
 * 评论管理资源基础路径
 */
export const resource = '/admin/comments'

/**
 * 查询单条评论的完整详情
 *
 * @param {string} id 评论主键 ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 评论详情响应数据
 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/**
 * 批量删除选中的评论记录
 *
 * @param {Object} body 包含待删除评论 ID 列表的请求体
 * @returns {Promise<Object>} 批量删除响应数据
 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}

/**
 * 批量审核评论（通过或拒绝展示）
 *
 * @param {Object} body 包含评论 ID 列表与审核状态的请求体
 * @returns {Promise<Object>} 批量审核响应数据
 */
export function review(body) {
  return reviewResourceBatch(resource, body)
}
