import assert from 'node:assert/strict'
import { test } from 'node:test'
import { combineTrendRows, makeTrendOption } from '../src/chartOptions.js'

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
