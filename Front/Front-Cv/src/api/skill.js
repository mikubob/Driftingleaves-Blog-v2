import { assertResponse, getAllPages } from '../utils/request.js'

/**
 * 按接口顺序读取全部可见技能。
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object[]>} 技能列表
 */
export async function getSkills(signal) {
  const records = await getAllPages('/cv/skills', signal)
  assertResponse(
    records.every(
      (item) => item && typeof item.skillId === 'string' && typeof item.name === 'string'
    )
  )
  return records.map(({ skillId, name, description = null, icon = null }) => ({
    skillId,
    name,
    description,
    icon
  }))
}
