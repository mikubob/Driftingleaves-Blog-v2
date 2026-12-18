import {
  getAllPages,
  isDate,
  isId,
  textField,
  assertResponse,
  isNullableWebUrl,
  isText
} from '../utils/request.js'

const experienceFields = {
  experienceId: isId,
  experienceType: (value) => [0, 1, 2].includes(value),
  title: textField(200),
  subtitle: textField(200, { nullable: true }),
  logoUrl: isNullableWebUrl,
  startDate: isDate,
  endDate: (value) => value === null || isDate(value),
  htmlContent: isText
}

/**
 * 按接口顺序读取全部可见经历。
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object[]>} 教育、工作和项目经历
 */
export async function getExperiences(signal) {
  const records = await getAllPages('/cv/experiences', experienceFields, signal)
  assertResponse(
    records.every(({ startDate, endDate }) => endDate === null || startDate <= endDate)
  )
  return records
}
