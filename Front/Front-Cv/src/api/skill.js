import { getAllPages, isIcon, isId, isNullableText, isText } from '../utils/request.js'

const skillFields = {
  skillId: isId,
  name: isText,
  description: isNullableText,
  icon: isIcon,
  sortOrder: Number.isInteger,
}

/** 按后端顺序读取全部可见技能。 */
export function getSkills(signal) {
  return getAllPages('/cv/skills', skillFields, signal)
}
