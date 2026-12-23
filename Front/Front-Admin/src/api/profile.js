/**
 * 站长资料接口模块 - 提供前台首页展示用的站长公开资料读取与保存接口
 * 与个人账号资料（/admin/me/profile）区分，本模块维护博客对外展示的站长简介与名片信息
 */
import { request } from '../utils/request.js'

/**
 * 查询当前站点配置的站长公开资料
 *
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 站长资料响应数据
 */
export function getProfile(signal) {
  return request('/admin/home/profile', { signal })
}

/**
 * 全量保存站长公开资料配置
 *
 * @param {Object} body 站长资料表单数据
 * @returns {Promise<Object>} 保存结果响应数据
 */
export function saveProfile(body) {
  return request('/admin/home/profile', { method: 'PUT', body })
}
