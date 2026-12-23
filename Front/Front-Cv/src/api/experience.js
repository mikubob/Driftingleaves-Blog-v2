/**
 * 简历经历接口模块 - 负责读取全部公开的教育、工作与项目经历
 * 逐页拉取经历记录，校验关键字段、经历类型枚举与图标链接安全性后提取页面展示字段。
 */
import { assertResponse, getAllPages, isSafeUrl } from '../utils/request.js'

/**
 * 按接口顺序读取全部可见经历
 *
 * 自动遍历全部公开分页，验证每条经历的 ID、类型（0 教育 / 1 工作 / 2 项目）、
 * 标题、服务端清理后的 HTML 正文及可选 Logo 链接安全性，仅保留前端展示所需字段。
 *
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object[]>} 教育、工作和项目经历
 */
export async function getExperiences(signal) {
  // 1. 逐页拉取全部公开经历记录，保持服务端返回的展示顺序
  const records = await getAllPages('/cv/experiences', signal)
  // 2. 校验每条经历的核心字段类型、枚举范围与 Logo 外链安全性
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
  // 3. 过滤内部排序等无关字段，仅映射简历时间线所需的展示结构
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
