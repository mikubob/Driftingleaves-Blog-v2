import { getAllPages, isDate, isId, isNullableText, isNullableWebUrl, isText } from '../utils/request.js'

const experienceFields = {
  experienceId: isId,
  experienceType: (value) => [0, 1, 2].includes(value),
  title: isText,
  subtitle: isNullableText,
  logoUrl: isNullableWebUrl,
  startDate: isDate,
  endDate: (value) => value === null || isDate(value),
  htmlContent: isText,
  sortOrder: Number.isInteger,
}

/** 按后端顺序读取全部可见经历，0 教育、1 工作、2 项目。 */
export function getExperiences(signal) {
  return getAllPages('/cv/experiences', experienceFields, signal)
}
