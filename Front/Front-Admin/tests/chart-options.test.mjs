/**
 * 统计图表测试
 * 验证按日期合并趋势时保留缺失周期和大整数，并检查深浅主题配色。
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { combineTrendRows, makeCategoryGrays, makeProvinceOption, makeRankingOption, makeTrendOption } from '../src/utils/chartOptions.js'

test('趋势按 UTC 日期合并，保留缺失周期和 BIGINT 字符串', () => {
  const rows = combineTrendRows(
    [{ date: '2026-01-02', pageViewCount: '9007199254740993', granularity: 'day' }],
    [
      { date: '2026-01-01', newVisitorCount: '3', granularity: 'day' },
      { date: '2026-01-02', newVisitorCount: '0', granularity: 'day' },
    ],
  )

  const palette = {
    surface: '#191d24', border: '#2b313e', text: '#e4e7ee',
    muted: '#8b93a3', accent: '#f4f4f5', secondary: '#9aa2b1',
  }
  const option = makeTrendOption(rows, palette)

  assert.deepEqual(option.xAxis.data, ['2026-01-01', '2026-01-02'])
  assert.deepEqual(option.series[0].data, [{ value: null }, { value: '9007199254740993' }])
  assert.equal(option.series[1].lineStyle.color, palette.muted)
  assert.equal(option.series[1].lineStyle.type, 'dashed')
  assert.equal(option.tooltip.backgroundColor, palette.surface)
  assert.equal(option.yAxis.splitLine.lineStyle.type, 'dashed')
  assert.equal(option.tooltip.formatter([
    { name: '<日>', seriesName: '浏览量', data: option.series[0].data[1] },
    { name: '<日>', seriesName: '新访客', data: option.series[1].data[1] },
  ]), '&lt;日&gt;<br/>浏览量：9,007,199,254,740,993<br/>新访客：0')
})

test('暗色趋势图使用单独的网格色', () => {
  const palette = {
    surface: '#232323', border: '#333333', grid: '#555555', text: '#e5e5e5',
    muted: '#a0a0a0', accent: '#c8c8c8', secondary: '#b0b0b0',
    dark: true,
  }
  const trend = makeTrendOption([], palette)
  assert.equal(trend.xAxis.axisLine.lineStyle.color, palette.grid)
  assert.equal(trend.yAxis.splitLine.lineStyle.color, palette.grid)
  assert.equal(trend.tooltip.borderColor, palette.border)

})

test('亮暗灰阶覆盖空数据、单项和 2 至 32 项，按顺序均匀变化', () => {
  for (const { dark, start, end } of [
    { dark: false, start: '#18181b', end: '#d0d4dc' },
    { dark: true, start: '#e0e0e0', end: '#4a4a4a' },
  ]) {
    assert.deepEqual(makeCategoryGrays(0, dark), [])
    assert.deepEqual(makeCategoryGrays(1, dark), [start])
    for (const count of [2, 5, 11, 21, 32]) {
      const colors = makeCategoryGrays(count, dark)
      assert.equal(colors.length, count)
      assert.equal(colors[0], start)
      assert.equal(colors.at(-1), end)
      for (const channel of [1, 3, 5]) {
        const levels = colors.map((color) => Number.parseInt(color.slice(channel, channel + 2), 16))
        const steps = levels.slice(1).map((level, index) => dark ? levels[index] - level : level - levels[index])
        assert.ok(steps.every((step) => step > 0))
        assert.ok(Math.max(...steps) - Math.min(...steps) <= 1)
      }
    }
  }
})

test('环图和排行随当前数据变化，保留分隔、排序及原始计数', () => {
  const palette = { surface: '#232323', dark: true }
  const rows = [
    { province: '湖南', visitorCount: '9007199254740993', pageViewCount: '9007199254740994' },
    { province: null, visitorCount: '3', pageViewCount: '4' },
  ]
  const labels = ['第一项', '第二项']
  const province = makeProvinceOption(rows, palette)
  const ranking = makeRankingOption(rows, labels, palette)
  assert.deepEqual(province.series[0].data, [
    { name: '湖南', value: '9007199254740993' },
    { name: '未知', value: '3' },
  ])
  assert.equal(province.series[0].itemStyle.borderColor, palette.surface)
  assert.equal(province.legend.type, 'scroll')
  assert.deepEqual(ranking.yAxis.data, labels)
  assert.equal(ranking.yAxis.inverse, true)
  assert.deepEqual(ranking.series[0].data.map((item) => item.itemStyle.color), province.color)
  assert.equal(ranking.series[0].data[0].value, '9007199254740994')

  assert.deepEqual(makeProvinceOption([], palette).color, [])
  assert.deepEqual(makeProvinceOption([], palette).series[0].data, [])
  assert.deepEqual(makeRankingOption([], [], palette).series[0].data, [])
})
