import { validDateOnly } from '../../lib/date-only.mjs';

export { dateForPicker as statisticsPickerDate, dateFromPicker as statisticsDateFromPicker } from '../../lib/date-only.mjs';

/** 返回相对指定时间偏移若干天后的 UTC 报表日期。 */
export function utcStatisticsDate(offsetDays = 0, timestamp = Date.now()) {
  return new Date(timestamp + offsetDays * 86_400_000).toISOString().slice(0, 10);
}

/** 按服务端统计周期显示年份、月份或完整日期。 */
export function statisticsPeriodLabel(row: { date: string; granularity?: string }, compact = false) {
  if (row.granularity === 'year') return row.date.slice(0, 4);
  if (row.granularity === 'month') return row.date.slice(0, 7);
  return compact ? row.date.slice(5) : row.date;
}

/**
 * 报表日期校验
 * 起止日期均计入报表，结束日期必须早于起始日期满十年的当天。
 */
export function validStatisticsRange(begin: string, end: string) {
  if (!validDateOnly(begin) || !validDateOnly(end)) return false;
  if (begin < '1000-01-01' || end < '1000-01-01') return false;
  const limit = new Date(begin);
  const month = limit.getUTCMonth();
  limit.setUTCFullYear(limit.getUTCFullYear() + 10);
  // 闰日加十年时取二月末，与服务端 LocalDate.plusYears 一致。
  if (limit.getUTCMonth() !== month) limit.setUTCDate(0);
  return end >= begin && Date.parse(end) < limit.getTime();
}
