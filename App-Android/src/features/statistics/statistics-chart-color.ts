/**
 * 统计图灰度分配
 * 根据项目顺序和当前主题确定色阶，使图形与背景轨道保持对比。
 */
export function statisticsChartColor(index: number, count: number, isDark: boolean) {
  const start = isDark ? 235 : 38;
  const end = isDark ? 125 : 137;
  const position = index / Math.max(1, count - 1);
  const gray = Math.round(start + (end - start) * position).toString(16);
  return `#${gray.repeat(3)}`;
}
