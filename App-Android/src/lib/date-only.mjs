/**
 * 日历日期转换
 * 在本地选择器与年月日字符串之间转换，避免跨时区后日期偏移。
 */

/**
 * 将日历日期交给本地选择器，避免 UTC 转换导致日期偏移。
 * @param {string} value
 */
export function dateForPicker(value) {
  return new Date(`${value}T12:00:00`);
}

/**
 * 将所选日历日期保存为 YYYY-MM-DD。
 * @param {Date} date
 */
export function dateFromPicker(date) {
  const year = String(date.getFullYear()).padStart(4, '0');
  const month = String(date.getMonth() + 1).padStart(2, '0');
  const day = String(date.getDate()).padStart(2, '0');
  return `${year}-${month}-${day}`;
}

/**
 * 校验真实存在的日历日期，拒绝二月三十日等自动进位的输入。
 * @param {string} value
 */
export function validDateOnly(value) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
  if (value < '0001-01-01') return false;
  const time = Date.parse(value);
  return Number.isFinite(time) && new Date(time).toISOString().slice(0, 10) === value;
}
