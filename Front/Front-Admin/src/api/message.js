/**
 * 留言管理接口模块 - 提供访客留言的详情查询、批量审核、回复与批量删除接口
 * 基于通用资源接口扩展后台管理员回复功能，供留言管理页面处理访客互动
 */
import { request } from '../utils/request.js'
import { deleteResourceBatch, getResourceDetail, reviewResourceBatch } from './resource.js'

/**
 * 留言管理资源基础路径
 */
export const resource = '/admin/messages'

/**
 * 查询单条留言的完整详情与上下文
 *
 * @param {string} id 留言主键 ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 留言详情响应数据
 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/**
 * 批量删除选中的留言记录
 *
 * @param {Object} body 包含待删除留言 ID 列表的请求体
 * @returns {Promise<Object>} 批量删除响应数据
 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}

/**
 * 批量审核留言（通过或拒绝公开展示）
 *
 * @param {Object} body 包含留言 ID 列表与审核结果的请求体
 * @returns {Promise<Object>} 批量审核响应数据
 */
export function review(body) {
  return reviewResourceBatch(resource, body)
}

/**
 * 以管理员身份回复指定访客留言
 *
 * @param {string} id 被回复的留言主键 ID
 * @param {Object} body 回复正文请求体
 * @returns {Promise<Object>} 回复提交响应数据
 */
export function reply(id, body) {
  return request(`${resource}/${id}/replies`, { method: 'POST', body })
}
