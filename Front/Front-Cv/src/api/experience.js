import { assertResponse, getAllPages, isSafeUrl } from '../utils/request.js'

/**
 * 按接口顺序读取全部可见经历。
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object[]>} 教育、工作和项目经历
 */
export async function getExperiences(signal) {
  const records = await getAllPages('/cv/experiences', signal)
  assertResponse(
    records.every(
      (item) =>
        item &&
        typeof item.experienceId === 'string' &&
        [0, 1, 2].includes(item.experienceType) &&
        typeof item.title === 'string' &&
        typeof item.htmlContent === 'string' &&
        (item.logoUrl == null || isSafeUrl(item.logoUrl))
    )
  )
  return records.map(
    ({
      experienceId,
      experienceType,
      title,
      subtitle = null,
      logoUrl = null,
      startDate,
      endDate = null,
      htmlContent
    }) => ({
      experienceId,
      experienceType,
      title,
      subtitle,
      logoUrl,
      startDate,
      endDate,
      htmlContent
    })
  )
}
