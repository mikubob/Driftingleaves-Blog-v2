/**
 * 统计图表配置工具模块 - 负责将后台统计数据组装为 ECharts 可直接渲染的配置项
 * 涵盖浏览量/访客趋势合并、明暗主题单色灰阶生成，以及趋势折线图、水平排行图与省份环形图配置构建
 */
import { formatCount, formatTrendDate } from './format.js'
import { format } from 'echarts/core.js'

/**
 * 按 UTC 统计周期合并浏览量与新访客两条序列
 * 两个序列存在不同日期覆盖时保留全部周期并将缺失指标留空，最终按日期字符串升序排列
 *
 * @param {Object[]} views 浏览量周期统计列表
 * @param {Object[]} visitors 新访客周期统计列表
 * @returns {Object[]} 按日期升序合并后的趋势记录列表
 */
export function combineTrendRows(views, visitors) {
  // 1. 先以浏览量数据的统计日期建立索引表
  const periods = new Map()
  for (const row of views) {
    periods.set(row.date, { date: row.date, granularity: row.granularity, pageViewCount: row.pageViewCount })
  }
  // 2. 合入新访客数据，补齐仅在访客序列中出现的周期并保留空缺字段
  for (const row of visitors) {
    const period = periods.get(row.date) ?? { date: row.date, granularity: row.granularity }
    periods.set(row.date, { ...period, newVisitorCount: row.newVisitorCount })
  }
  // 3. 按 ISO 日期字符串字典序排列输出，确保横轴时间顺序一致
  return [...periods.values()].sort((left, right) => left.date.localeCompare(right.date))
}

/**
 * 格式化图表悬浮提示框内容并对标签和系列名称执行 HTML 转义
 * 保留原始 BIGINT 字符串精度，饼图场景额外附带百分比展示
 *
 * @param {Object|Object[]} params ECharts 传入的单个或一组数据点上下文
 * @returns {string} 经过 HTML 转义的多行提示文本
 */
function countTooltip(params) {
  // 1. 统一归一化为数组并处理空数据边界
  const items = Array.isArray(params) ? params : [params]
  if (!items.length) {
    return ''
  }
  // 2. 逐条转义系列名并格式化大整数计数，饼图追加百分比说明
  const lines = items.map((item) => {
    const count = formatCount(item.data?.value)
    const percent = item.seriesType === 'pie' ? ` (${item.percent}%)` : ''
    return `${format.encodeHTML(item.seriesName)}：${count}${percent}`
  })
  return [format.encodeHTML(items[0].name), ...lines].join('<br/>')
}

/**
 * 构建与当前明暗主题一致的 ECharts 提示框基础配置
 * 启用容器边界限制与自动换行，防止长文章标题或来源 URL 撑破图表区域
 *
 * @param {Object} palette 当前主题色板
 * @returns {Object} ECharts tooltip 配置对象
 */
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

/**
 * 构建带虚线网格的数值坐标轴配置
 *
 * @param {Object} palette 当前主题色板
 * @returns {Object} ECharts 数值轴配置对象
 */
function valueAxis(palette) {
  return {
    type: 'value',
    splitLine: { lineStyle: { color: palette.grid || palette.border, type: 'dashed' } },
    axisLabel: { color: palette.muted, fontSize: 12 },
  }
}

/**
 * 按排名顺序生成均匀过渡的单色灰阶色板
 * 明暗主题分别选用与卡片底色区分度良好的起止灰度，保证首尾项均清晰可辨
 *
 * @param {number} count 分类项数量
 * @param {boolean} dark 当前是否为深色主题
 * @returns {string[]} 长度为 count 的十六进制颜色数组
 */
export function makeCategoryGrays(count, dark) {
  // 1. 根据明暗主题确定首项（最醒目）与末项（最柔和）的 RGB 端点
  const start = dark ? [224, 224, 224] : [24, 24, 27]
  const end = dark ? [74, 74, 74] : [208, 212, 220]
  // 2. 按索引线性插值各 RGB 通道并格式化为 #rrggbb
  return Array.from(Array(count).keys(), (index) => {
    const progress = index / Math.max(1, count - 1)
    const channels = start.map((value, channel) => Math.round(value + (end[channel] - value) * progress))
    return '#' + channels.map((value) => value.toString(16).padStart(2, '0')).join('')
  })
}

/**
 * 生成浏览量与新访客双系列趋势折线图配置
 * 同一时间轴下浏览量用实线、新访客用虚线区分，单点数据时主动显示圆点以便观察
 *
 * @param {Object[]} rows 合并排序后的周期趋势记录
 * @param {Object} palette 当前主题色板
 * @returns {Object} ECharts 折线图完整配置项
 */
export function makeTrendOption(rows, palette) {
  // 1. 定义两条趋势曲线的名称、取值字段、颜色和线型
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
    // 2. 按同一时间轴映射各周期数值，缺失周期保留 null 以便折线留空断开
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

/**
 * 生成水平条形浏览量排行图配置（用于热门文章与来源域名排行）
 * 坐标轴标签超长时截断展示，鼠标悬浮提示框则完整保留原名称与精确计数
 *
 * @param {Object[]} rows 排行统计记录列表
 * @param {string[]} labels 对应每条记录的展示标签
 * @param {Object} palette 当前主题色板
 * @returns {Object} ECharts 条形排行图配置项
 */
export function makeRankingOption(rows, labels, palette) {
  // 1. 按排行顺序生成由强到弱的灰阶配色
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
      // 2. 柱形值保留原始字符串计数，长名称仅在纵轴显示时截断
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

/**
 * 生成访客省份分布环形图配置
 * 右侧提供可翻页滚动图例，支持点击图例交互筛选；未识别到省份的记录归类为“未知”
 *
 * @param {Object[]} rows 省份访客统计记录列表
 * @param {Object} palette 当前主题色板
 * @returns {Object} ECharts 环形图配置项
 */
export function makeProvinceOption(rows, palette) {
  return {
    // 1. 为图例和扇区统一分配灰阶色板并配置可滚动纵向图例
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
      // 2. 省份字段为空时兜底显示“未知”，并用卡片底色描边分隔相邻扇区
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
