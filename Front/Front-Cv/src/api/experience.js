import {
  getAllPages,
  isDate,
  isId,
  isNullableText,
  isNullableWebUrl,
  isText
} from '../utils/request.js'

const experienceFields = {
  experienceId: isId,
  experienceType: (value) => [0, 1, 2].includes(value),
  title: isText,
  subtitle: isNullableText,
  logoUrl: isNullableWebUrl,
  startDate: isDate,
  endDate: (value) => value === null || isDate(value),
  htmlContent: isText,
  sortOrder: Number.isInteger
}

/**
 * 按接口顺序读取全部可见经历。
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object[]>} 教育、工作和项目经历
 */
export function getExperiences(signal) {
  return getAllPages('/cv/experiences', experienceFields, signal)
}
