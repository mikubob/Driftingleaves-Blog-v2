/**
 * 音乐管理接口模块 - 提供站点歌单曲目的详情读取、保存、元数据覆盖字段定义与批量删除接口
 * 配合文件模块的音频元数据解析接口，支持自动识别站内音频并按需手动覆盖曲目信息
 */
import { deleteResourceBatch, getResourceDetail, saveResource } from './resource.js'

/**
 * 音乐管理资源基础路径
 */
export const resource = '/admin/music'

/**
 * 支持手动覆盖音频内嵌信息的曲目字段枚举
 * 当某字段被列入覆盖集合时，服务端与前端优先采用管理员手工填写的值而非音频标签解析值
 */
export const overrideFields = ['TITLE', 'ARTIST', 'ALBUM', 'DURATION', 'COVER', 'LYRIC']

/**
 * 查询单首曲目的完整资料
 * 返回结果保留专辑信息、关联的站内音频文件 ID 以及手动覆盖字段清单
 *
 * @param {string} id 曲目主键 ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 曲目详情响应数据
 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/**
 * 新增曲目或保存曲目资料及字段覆盖配置
 *
 * @param {string|null|undefined} id 曲目主键 ID，新增时为空
 * @param {Object} body 曲目表单数据与覆盖项集合
 * @returns {Promise<Object>} 保存结果响应数据
 */
export function save(id, body) {
  return saveResource(resource, id, body)
}

/**
 * 批量删除选中的曲目记录
 *
 * @param {Object} body 包含待删除曲目 ID 列表的请求体
 * @returns {Promise<Object>} 批量删除响应数据
 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}
