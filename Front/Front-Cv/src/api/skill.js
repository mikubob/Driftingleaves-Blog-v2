/**
 * 简历技能接口模块 - 负责读取全部公开的专业技能列表
 * 逐页合并服务端技能数据，校验大整数字符串 ID 与名称字段后提取页面展示所需属性。
 */
import { assertResponse, getAllPages } from '../utils/request.js'

/**
 * 按接口顺序读取全部可见技能
 *
 * 逐页拉取全部公开技能，验证 ID 与技能名称均为字符串，并剔除排序值等无关属性。
 *
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object[]>} 技能列表
 */
export async function getSkills(signal) {
  // 1. 逐页拉取全部公开技能，保持服务端排序
  const records = await getAllPages('/cv/skills', signal)
  // 2. 校验每条技能记录的 ID 与名称格式
  assertResponse(
    records.every(
      (item) => item && typeof item.skillId === 'string' && typeof item.name === 'string'
    )
  )
  // 3. 映射页面展示所需的技能字段并补齐可选属性默认值
  return records.map(({ skillId, name, description = null, icon = null }) => ({
    skillId,
    name,
    description,
    icon
  }))
}
