/**
 * 通用资源接口模块 - 封装后台 REST 资源的标准增删改查、批量操作与选项拉取方法
 * 供各业务 API 模块复用以减少重复代码，并直接导出结构一致的标准资源接口实例
 */
import { getOptions, request } from '../utils/request.js'

/**
 * 按主键 ID 查询单条资源详情
 *
 * @param {string} resource 资源基础路径（如 /admin/articles）
 * @param {string} id 记录主键 ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 资源详情响应数据
 */
export function getResourceDetail(resource, id, signal) {
  return request(`${resource}/${id}`, { signal })
}

/**
 * 新增或更新单条资源记录
 * 存在 id 时调用 PUT 更新接口，未传入 id 时调用 POST 新增接口
 *
 * @param {string} resource 资源基础路径
 * @param {string|null|undefined} id 记录主键 ID，新增时为空
 * @param {Object} body 资源表单提交字段
 * @returns {Promise<Object>} 保存结果响应数据
 */
export function saveResource(resource, id, body) {
  if (id) {
    return request(`${resource}/${id}`, { method: 'PUT', body })
  }
  return request(resource, { method: 'POST', body })
}

/**
 * 批量删除指定资源记录
 *
 * @param {string} resource 资源基础路径
 * @param {Object} body 包含待删除 ID 列表的请求体
 * @returns {Promise<Object>} 批量删除响应数据
 */
export function deleteResourceBatch(resource, body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}

/**
 * 批量修改指定资源记录的启用或发布状态
 *
 * @param {string} resource 资源基础路径
 * @param {Object} body 包含 ID 列表与目标状态的请求体
 * @returns {Promise<Object>} 状态更新响应数据
 */
export function updateResourceStatus(resource, body) {
  return request(`${resource}/batch-status`, { method: 'PUT', body })
}

/**
 * 批量审核指定资源记录
 * 常用于评论、留言等包含审核流转的内容管理模块
 *
 * @param {string} resource 资源基础路径
 * @param {Object} body 包含 ID 列表与审核结果的请求体
 * @returns {Promise<Object>} 批量审核响应数据
 */
export function reviewResourceBatch(resource, body) {
  return request(`${resource}/batch-review`, { method: 'PUT', body })
}

/**
 * 拉取指定资源的全部可选记录
 * 底层会自动循环分页直至尾页，适合下拉框、选择器等需要全量选项的场景
 *
 * @param {string} resource 资源基础路径
 * @param {Object} [params] 附加筛选参数（例如仅查询启用状态）
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object[]>} 合并后的全部选项记录
 */
export function getResourceOptions(resource, params = {}, signal) {
  return getOptions(resource, params, signal)
}

/**
 * 生成标准增删改查资源接口对象
 * 仅暴露 resource、getDetail、save 与 deleteBatch 四个通用成员，适用于无特殊子接口的管理模块
 *
 * @param {string} resource 资源基础路径
 * @returns {{ resource: string, getDetail: Function, save: Function, deleteBatch: Function }} 标准资源接口对象
 */
function createCrudApi(resource) {
  return {
    resource,
    getDetail: (id, signal) => getResourceDetail(resource, id, signal),
    save: (id, body) => saveResource(resource, id, body),
    deleteBatch: (body) => deleteResourceBatch(resource, body),
  }
}

/**
 * 简历经历管理标准接口对象
 */
export const experienceApi = createCrudApi('/admin/cv/experiences')

/**
 * 简历技能管理标准接口对象
 */
export const skillApi = createCrudApi('/admin/cv/skills')

/**
 * 首页社交链接管理标准接口对象
 */
export const socialApi = createCrudApi('/admin/home/social-links')

/**
 * 友情链接管理标准接口对象
 */
export const linkApi = createCrudApi('/admin/links')
