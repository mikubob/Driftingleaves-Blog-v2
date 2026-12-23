/**
 * 目录与作者接口模块 - 提供博客前台分类、标签及作者目录与详情的 API 封装
 * 供分类页、标签页、作者页以及侧栏目录弹窗按需加载数据。
 */
import { getPage, request } from '../utils/request.js'

/**
 * 分页获取分类、标签或作者目录列表
 *
 * @param {string} type 目录类型（categories、tags 或 authors）
 * @param {object} params 分页或筛选条件
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 分页数据，记录总数和总页数均为字符串
 */
export function getDirectoryPage(type, params, signal) {
  return getPage(`/blog/${type}`, params, signal)
}

/**
 * 按路径别名获取单个分类或标签详情
 * 对别名进行 URL 编码，防止特殊字符影响路由解析。
 *
 * @param {string} type 分类体系类型（categories 或 tags）
 * @param {string} slug 路径别名
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 分类或标签详情业务数据
 */
export function getTaxonomy(type, slug, signal) {
  return request(`/blog/${type}/${encodeURIComponent(slug)}`, { signal })
}

/**
 * 获取指定作者的公开资料信息
 *
 * @param {string} userId 作者字符串 ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object>} 作者公开资料业务数据
 */
export function getAuthor(userId, signal) {
  return request(`/blog/authors/${userId}`, { signal })
}
