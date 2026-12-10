export type DateTimeRange = { begin: string; end: string };

/** 将本机选中的日期时间按分钟转换为接口使用的 UTC 时间。 */
export function pickerTimeToUtc(date: Date) {
  return new Date(Math.floor(date.getTime() / 60_000) * 60_000).toISOString();
}

/** 校验可单独填写的起止时间，开始计入且结束不计入。 */
export function dateTimeRangeError({ begin, end }: DateTimeRange) {
  for (const value of [begin, end]) {
    if (!value) continue;
    const date = new Date(value);
    if (!/^[1-9]\d{3}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/.test(value) ||
        Number.isNaN(date.getTime()) || date.toISOString() !== value) {
      return '请填写有效的 UTC 时间，精确到毫秒';
    }
  }
  if (begin && end && begin >= end) return '结束时间必须晚于开始时间';
  return '';
}
