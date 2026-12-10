import { formatCount, formatTrendDate } from './format.js'
import { format } from 'echarts/core.js'

/** 按 UTC 周期合并浏览量与新访客，缺少的周期数据保持为空。 */
export function combineTrendRows(views, visitors) {
  const periods = new Map()
  for (const row of views) {
    periods.set(row.date, { date: row.date, granularity: row.granularity, pageViewCount: row.pageViewCount })
  }
  for (const row of visitors) {
    const period = periods.get(row.date) ?? { date: row.date, granularity: row.granularity }
    periods.set(row.date, { ...period, newVisitorCount: row.newVisitorCount })
  }
  return [...periods.values()].sort((left, right) => left.date.localeCompare(right.date))
}

// 外部标题先转义，提示框直接读取原始计数字符串。
function countTooltip(params) {
  const items = Array.isArray(params) ? params : [params]
  if (!items.length) return ''
  const lines = items.map((item) => {
    const count = formatCount(item.data?.value)
    const percent = item.seriesType === 'pie' ? ` (${item.percent}%)` : ''
    return `${format.encodeHTML(item.seriesName)}：${count}${percent}`
  })
  return [format.encodeHTML(items[0].name), ...lines].join('<br/>')
}

function tooltip(palette) {
  return {
    renderMode: 'html',
    confine: true,
    backgroundColor: palette.surface,
    borderColor: palette.border,
    textStyle: { color: palette.text },
    extraCssText: 'max-width: min(360px, 60vw); white-space: normal; overflow-wrap: anywhere;',
    formatter: countTooltip,
  }
}

function valueAxis(palette) {
  return {
    type: 'value',
    splitLine: { lineStyle: { color: palette.grid || palette.border, type: 'dashed' } },
    axisLabel: { color: palette.muted, fontSize: 12 },
  }
}

/** 按展示顺序生成灰阶，首尾颜色与卡片背景保持区分。 */
export function makeCategoryGrays(count, dark) {
  const start = dark ? [224, 224, 224] : [24, 24, 27]
  const end = dark ? [74, 74, 74] : [208, 212, 220]
  return Array.from({ length: count }, (_, index) => {
    const progress = index / Math.max(1, count - 1)
    const channels = start.map((value, channel) => Math.round(value + (end[channel] - value) * progress))
    return '#' + channels.map((value) => value.toString(16).padStart(2, '0')).join('')
  })
}

/** 生成双系列趋势图，按同一日期展示浏览量与新访客。 */
export function makeTrendOption(rows, palette) {
  const metrics = [
    { name: '浏览量', key: 'pageViewCount', color: palette.accent, type: 'solid' },
    { name: '新访客', key: 'newVisitorCount', color: palette.muted, type: 'dashed' },
  ]
  return {
    tooltip: { ...tooltip(palette), trigger: 'axis' },
    grid: { left: 12, right: 20, top: 24, bottom: 12, containLabel: true },
    xAxis: {
      type: 'category',
      data: rows.map(formatTrendDate),
      axisLine: { lineStyle: { color: palette.grid || palette.border } },
      axisLabel: { color: palette.muted, fontSize: 12, hideOverlap: true },
    },
    yAxis: valueAxis(palette),
    series: metrics.map(({ name, key, color, type }) => ({
      name,
      type: 'line',
      data: rows.map((row) => ({ value: row[key] ?? null })),
      smooth: true,
      showSymbol: rows.length === 1,
      symbol: 'circle',
      symbolSize: 8,
      lineStyle: { color, width: 2, type },
      itemStyle: { color },
    })),
  }
}

/** 生成浏览量排行，提示框保留完整名称与精确计数。 */
export function makeRankingOption(rows, labels, palette) {
  const colors = makeCategoryGrays(rows.length, palette.dark)
  return {
    tooltip: {
      ...tooltip(palette),
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
    },
    grid: { left: 12, right: 20, top: 16, bottom: 12, containLabel: true },
    xAxis: valueAxis(palette),
    yAxis: {
      type: 'category',
      inverse: true,
      data: labels,
      axisLabel: { color: palette.secondary, fontSize: 12, width: 108, overflow: 'truncate' },
      axisLine: { lineStyle: { color: palette.grid || palette.border } },
    },
    series: [{
      name: '浏览量',
      type: 'bar',
      data: rows.map((row, index) => ({
        value: row.pageViewCount,
        itemStyle: { color: colors[index] },
      })),
      barMaxWidth: 20,
      itemStyle: { borderRadius: [0, 4, 4, 0] },
    }],
  }
}

/** 生成省份分布，沿用图例筛选。 */
export function makeProvinceOption(rows, palette) {
  return {
    tooltip: { ...tooltip(palette), trigger: 'item' },
    color: makeCategoryGrays(rows.length, palette.dark),
    legend: {
      type: 'scroll',
      orient: 'vertical',
      right: 0,
      top: 'center',
      textStyle: { color: palette.secondary, fontSize: 12, width: 96, overflow: 'truncate' },
      pageTextStyle: { color: palette.secondary },
      pageIconColor: palette.secondary,
      pageIconInactiveColor: palette.border,
      icon: 'circle',
    },
    series: [{
      name: '访客数',
      type: 'pie',
      radius: ['40%', '68%'],
      center: ['34%', '50%'],
      label: { show: false },
      labelLine: { show: false },
      data: rows.map((row) => ({ name: row.province || '未知', value: row.visitorCount })),
      itemStyle: { borderColor: palette.surface, borderWidth: 2 },
    }],
  }
}
