import {
  assertResponse,
  isDate,
  isUtcTime,
  textField,
  matchesFields,
  request
} from '../utils/request.js'

/**
 * 读取唯一公开的站点配置，校验审计信息后仅返回展示字段。
 * @param {AbortSignal} [signal] 取消请求的信号
 * @returns {Promise<{title: string, description: string, icp: string, publicSecurityRecord: string, startDate: string|null}|null>} 已校验的数据，未配置时返回 null
 */
export async function getSiteConfig(signal) {
  const data = await request('/home/configs', { signal })
  assertResponse(Array.isArray(data) && data.length <= 1)
  if (!data.length) {
    return null
  }
  const [site] = data
  assertResponse(
    matchesFields(site, {
      configKey: (value) => value === 'site',
      isPublic: (value) => value === 1,
      description: (value) => value === null || typeof value === 'string',
      updateTime: isUtcTime,
      configValue: (value) =>
        matchesFields(value, {
          title: textField(100),
          description: textField(500, { empty: true }),
          icp: textField(100, { empty: true }),
          publicSecurityRecord: textField(100, { empty: true }),
          startDate: (date) => date === null || isDate(date)
        })
    })
  )
  const { title, description, icp, publicSecurityRecord, startDate } = site.configValue
  return { title, description, icp, publicSecurityRecord, startDate }
}
