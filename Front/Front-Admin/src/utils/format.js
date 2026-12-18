import dayjs from 'dayjs'

const countFormatter = new Intl.NumberFormat('zh-CN')

/**
 * 按服务端统计周期显示日期，日数据保持完整日期。
 * @param {Object} row 当前记录
 * @returns {string} 周期标签
 */
export function formatTrendDate(row) {
  if (row.granularity === 'year') {
    return row.date.slice(0, 4)
  }
  if (row.granularity === 'month') {
    return row.date.slice(0, 7)
  }
  return row.date
}

/**
 * 显示时间时转为本地时间，不把本地时间字符串写回接口。
 * @param {string|number} value 时间值
 * @returns {string} 本地时间或占位符
 */
export function formatTime(value) {
  if (!value) {
    return '—'
  }
  const time = dayjs(new Date(value))
  return time.isValid() ? time.format('YYYY/M/D HH:mm') : '—'
}

/**
 * 格式化十进制计数，用 BigInt 保留精度，无有效计数时显示占位符。
 * @param {string} value 十进制计数
 * @returns {string} 计数文本或占位符
 */
export function formatCount(value) {
  return typeof value === 'string' && /^\d+$/.test(value)
    ? countFormatter.format(BigInt(value))
    : '—'
}

/**
 * 计算展示比例，只把最终有限比例转为数字，原始计数保留 BIGINT 精度。
 * @param {string} value 十进制计数
 * @param {string} maximum 十进制最大值
 * @returns {number} 百分比
 */
export function ratio(value, maximum) {
  const max = BigInt(maximum || '0')
  return max === 0n ? 0 : Number((BigInt(value) * 10000n) / max) / 100
}

/** 用整数比例计算滚动中的计数，只有动画进度参与浮点运算。 */
export function interpolateCount(start, end, progress) {
  const scale = 1000000n
  const weight = BigInt(Math.round(progress * 1000000))
  const value = BigInt(start) * (scale - weight) + BigInt(end) * weight
  return ((value + scale / 2n) / scale).toString()
}
