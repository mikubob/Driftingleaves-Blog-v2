import { getAllPages, isIcon, isId, textField } from '../utils/request.js'

const skillFields = {
  skillId: isId,
  name: textField(64),
  description: textField(500, { nullable: true }),
  icon: isIcon
}

/**
 * 按接口顺序读取全部可见技能。
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object[]>} 技能列表
 */
export function getSkills(signal) {
  return getAllPages('/cv/skills', skillFields, signal)
}
