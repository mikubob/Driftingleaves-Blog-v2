/**
 * 校验真实的 UTC 日历日期，报表区间含首尾且最多 10 年。
 * @param {string} begin 起始日期
 * @param {string} end 结束日期
 * @returns {boolean} 日期和跨度是否有效
 */
export function validStatisticsRange(begin, end) {
  for (const value of [begin, end]) {
    if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value)) {
      return false
    }
    if (value < '1000-01-01') {
      return false
    }
    const time = Date.parse(value)
    if (!Number.isFinite(time) || new Date(time).toISOString().slice(0, 10) !== value) {
      return false
    }
  }
  const limit = new Date(begin)
  const month = limit.getUTCMonth()
  limit.setUTCFullYear(limit.getUTCFullYear() + 10)
  // 二月二十九日加十年时取二月末，与服务端 LocalDate.plusYears 一致。
  if (limit.getUTCMonth() !== month) {
    limit.setUTCDate(0)
  }
  return end >= begin && Date.parse(end) < limit.getTime()
}
