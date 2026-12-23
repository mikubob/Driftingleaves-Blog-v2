/**
 * 站点配置接口模块 - 提供按键读取与更新全局站点系统参数的接口
 * 供站点配置页面读写博客基础信息、展示开关、SEO 与安全策略等键值配置项
 */
import { request } from '../utils/request.js'

/**
 * 按配置键查询对应的站点配置项
 *
 * @param {string} key 配置键名称
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 对应配置项的响应数据
 */
export function getSetting(key, signal) {
  return request(`/admin/configs/${key}`, { signal })
}

/**
 * 按配置键保存或更新站点配置项
 *
 * @param {string} key 配置键名称
 * @param {Object} body 配置值与描述提交字段
 * @returns {Promise<Object>} 保存结果响应数据
 */
export function saveSetting(key, body) {
  return request(`/admin/configs/${key}`, { method: 'PUT', body })
}
