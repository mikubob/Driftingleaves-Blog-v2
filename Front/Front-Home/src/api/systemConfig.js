import { assertResponse, isDate, isText, matchesFields, request } from '../utils/request.js'

/** 查询公开站点配置，没有配置时返回 null。 */
export async function getSiteConfig(signal) {
  const data = await request('/home/configs', { signal })
  assertResponse(Array.isArray(data) && data.every((item) => matchesFields(item, {
    configKey: (value) => value === 'site',
    isPublic: (value) => value === 1,
    configValue: (value) => matchesFields(value, {
      title: isText,
      description: isText,
      icp: isText,
      publicSecurityRecord: isText,
      startDate: (date) => date === null || isDate(date),
    }),
  })))
  return data[0]?.configValue ?? null
}
