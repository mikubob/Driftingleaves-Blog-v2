/**
 * 文章管理接口模块 - 提供后台文章的查询、编辑、状态变更与回收站接口
 * 基于通用资源接口封装文章详情、保存、批量状态切换及回收站流转操作，供文章列表与文章编辑器调用
 */
import { request } from '../utils/request.js'
import { getResourceDetail, saveResource, updateResourceStatus } from './resource.js'

/**
 * 文章管理资源基础路径
 * 列表分页查询与各文章操作均基于该接口前缀拼接
 */
export const resource = '/admin/articles'

/**
 * 查询指定文章的完整详情
 *
 * @param {string} id 文章主键 ID（十进制字符串）
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 包含文章正文、分类标签及配置项的响应数据
 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/**
 * 新增文章或保存已有文章的编辑内容
 * 传入 id 时按更新接口提交，省略 id 时按新建接口提交
 *
 * @param {string|null|undefined} id 文章主键 ID，新建文章时为空
 * @param {Object} body 文章表单提交数据
 * @returns {Promise<Object>} 保存结果响应数据
 */
export function save(id, body) {
  return saveResource(resource, id, body)
}

/**
 * 批量修改文章的发布或草稿状态
 *
 * @param {Object} body 批量状态变更请求体（含目标文章 ID 列表与目标状态）
 * @returns {Promise<Object>} 状态变更响应数据
 */
export function updateStatus(body) {
  return updateResourceStatus(resource, body)
}

/**
 * 将文章批量移入回收站、从回收站还原或执行永久删除
 * 根据操作类型映射到对应的回收站子接口路径，调用前需由界面做好确认提示
 *
 * @param {'recycle'|'restore'|'purge'} operation 回收站操作类型（recycle 移入回收站、restore 还原、purge 永久删除）
 * @param {string[]} ids 待处理的文章 ID 列表
 * @returns {Promise<Object>} 操作结果响应数据
 */
export function manageTrash(operation, ids) {
  const actions = { recycle: 'batch-recycle', restore: 'batch-restore', purge: 'batch-permanent-delete' }
  return request(`${resource}/${actions[operation]}`, { method: 'POST', body: { ids } })
}
