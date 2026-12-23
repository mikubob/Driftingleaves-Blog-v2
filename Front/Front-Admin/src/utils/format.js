/**
 * 数据格式化与日期校验工具模块 - 提供时间展示、大整数计数格式化、比例计算、动画插值与报表区间校验
 * 面向后端返回的 BIGINT 字符串计数全程采用 BigInt 运算，避免超过 JS 安全整数上限后丢失精度
 */
import dayjs from 'dayjs'

/**
 * 中文环境千分位数字格式化器，可直接接收 BigInt 类型计数
 */
const countFormatter = new Intl.NumberFormat('zh-CN')

/**
 * 按服务端返回的统计粒度裁剪趋势图横轴日期标签
 * 按年统计显示 YYYY，按月统计显示 YYYY-MM，按日统计保留完整日期
 *
 * @param {{ date: string, granularity: string }} row 统计周期记录
 * @returns {string} 适合横轴展示的周期标签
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
 * 将时间戳或 ISO 时间字符串转为浏览器本地时区的展示文案
 * 仅用于界面显示，不得将格式化后的本地时间字符串回传给服务端接口
 *
 * @param {string|number|null|undefined} value 原始时间值
 * @returns {string} 格式化后的本地时间（YYYY/M/D HH:mm），空值或非法时间返回占位符 —
 */
export function formatTime(value) {
  if (!value) {
    return '—'
  }
  const time = dayjs(new Date(value))
  return time.isValid() ? time.format('YYYY/M/D HH:mm') : '—'
}

/**
 * 将非负十进制整数字符串格式化为带千分位的展示文案
 * 内部通过 BigInt 解析以保留完整精度，遇到空值或非数字字符串时返回占位符 —
 *
 * @param {string|unknown} value 服务端返回的十进制计数字符串
 * @returns {string} 千分位计数文本或占位符 —
 */
export function formatCount(value) {
  return typeof value === 'string' && /^\d+$/.test(value)
    ? countFormatter.format(BigInt(value))
    : '—'
}

/**
 * 计算当前计数值占最大计数值的展示百分比（保留两位小数）
 * 除法过程使用 BigInt 定点放大，仅将最终有限的百分比结果转为普通数字
 *
 * @param {string} value 当前项的十进制计数字符串
 * @param {string} maximum 作为分母的最大十进制计数字符串
 * @returns {number} 0~100 范围内的百分比数值，分母为 0 时返回 0
 */
export function ratio(value, maximum) {
  const max = BigInt(maximum || '0')
  return max === 0n ? 0 : Number((BigInt(value) * 10000n) / max) / 100
}

/**
 * 按动画进度在两个大整数计数之间执行定点线性插值
 * 仅把 0~1 动画进度换算为百万分比权重参与浮点舍入，大整数加权与四舍五入全程使用 BigInt 保证精度
 *
 * @param {string} start 动画起始十进制计数
 * @param {string} end 动画目标十进制计数
 * @param {number} progress 动画当前进度（0~1）
 * @returns {string} 当前帧对应的十进制计数字符串
 */
export function interpolateCount(start, end, progress) {
  const scale = 1000000n
  const weight = BigInt(Math.round(progress * 1000000))
  const value = BigInt(start) * (scale - weight) + BigInt(end) * weight
  return ((value + scale / 2n) / scale).toString()
}

/**
 * 校验统计报表的起始与结束 UTC 日历日期及最大 10 年跨度
 * 拒绝不存在的日历日期（如 2 月 30 日）、早于 1000-01-01 的日期以及结束早于起始的区间
 *
 * @param {string} begin 起始日期（YYYY-MM-DD）
 * @param {string} end 结束日期（YYYY-MM-DD）
 * @returns {boolean} 起始与结束日期均真实有效且区间长度合法时返回 true
 */
export function validStatisticsRange(begin, end) {
  // 1. 逐一校验起止日期格式、年份下限及真实公历存在性（防止 Date.parse 自动进位）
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

  // 2. 计算起始日期加 10 年后的排他上限日期，闰日加 10 年回落至二月末，与后端 LocalDate.plusYears 保持一致
  const limit = new Date(begin)
  const month = limit.getUTCMonth()
  limit.setUTCFullYear(limit.getUTCFullYear() + 10)
  // 二月二十九日加十年时取二月末，与服务端 LocalDate.plusYears 一致。
  if (limit.getUTCMonth() !== month) {
    limit.setUTCDate(0)
  }

  // 3. 要求结束日期不早于起始日期且严格小于 10 年上限
  return end >= begin && Date.parse(end) < limit.getTime()
}
