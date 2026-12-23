/**
 * 浏览记录接口模块 - 提供后台页面访问流水的批量清理接口
 * 列表分页直接通过资源基础路径查询，本模块仅封装浏览记录的批量删除操作
 */
import { deleteResourceBatch } from './resource.js'

/**
 * 浏览记录管理资源基础路径
 */
export const resource = '/admin/page-views'

/**
 * 批量删除选中的页面浏览记录
 *
 * @param {Object} body 包含待删除浏览记录 ID 列表的请求体
 * @returns {Promise<Object>} 批量删除响应数据
 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}
