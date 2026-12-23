/**
 * 友链接口模块 - 提供博客前台友链展示与个人友链申请管理的 API 封装
 * 涵盖公开友链分页查询，以及当前登录用户的友链申请状态读取、提交与撤回删除。
 */
import { getPage, request } from '../utils/request.js'

/**
 * 分页获取公开展示的友情链接列表
 *
 * @param {object} params 分页或筛选条件
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 分页数据，记录总数和总页数均为字符串
 */
export function getLinkPage(params, signal) {
  return getPage('/blog/links', params, signal)
}

/**
 * 获取当前登录账号的友链申请记录
 *
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 友链申请业务数据
 */
export function getLinkApplication(signal) {
  return request('/blog/me/link-application', { signal })
}

/**
 * 提交新的友情链接申请
 *
 * @param {object} body 站点名称、地址与简介等申请正文
 * @returns {Promise<object>} 提交结果业务数据
 */
export function submitLinkApplication(body) {
  return request('/blog/me/link-application', { method: 'POST', body })
}

/**
 * 删除当前账号的指定友链申请记录
 *
 * @param {string} linkId 友链申请字符串 ID
 * @returns {Promise<object>} 删除结果业务数据
 */
export function deleteLinkApplication(linkId) {
  return request(`/blog/me/link-application/${linkId}`, { method: 'DELETE' })
}
