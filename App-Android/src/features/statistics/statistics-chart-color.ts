/** 按图表项顺序均匀分配灰度，并与亮暗主题下的轨道保持对比。 */
export function statisticsChartColor(index: number, count: number, isDark: boolean) {
  const start = isDark ? 235 : 38;
  const end = isDark ? 125 : 137;
  const position = index / Math.max(1, count - 1);
  const gray = Math.round(start + (end - start) * position).toString(16);
  return `#${gray.repeat(3)}`;
}
