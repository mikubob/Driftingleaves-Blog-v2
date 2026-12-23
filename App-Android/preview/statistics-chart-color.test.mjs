/**
 * 统计图配色测试
 * 检查深浅主题下的灰度顺序与最小对比度。
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'

import { statisticsChartColor } from '../src/features/statistics/statistics-chart-color.ts'

test('亮色从深到浅，暗色从亮到暗，各档灰度均匀递进', () => {
  for (const isDark of [false, true]) {
    for (const count of [2, 7, 10, 30, 60, 120]) {
      const grays = Array.from({ length: count }, (_, index) => {
        const color = statisticsChartColor(index, count, isDark)
        assert.match(color, /^#([0-9a-f]{2})\1\1$/)
        return Number.parseInt(color.slice(1, 3), 16)
      })
      const averageStep = (grays.at(-1) - grays[0]) / (count - 1)
      for (let index = 1; index < count; index++) {
        const step = grays[index] - grays[index - 1]
        assert.ok(isDark ? step <= 0 : step >= 0)
        assert.ok(Math.abs(step - averageStep) < 1)
      }
    }
  }
})

test('单项使用对比最强的灰度，最淡一档与主题轨道仍有 3:1 对比度', () => {
  const luminance = (channel) => ((channel / 255 + 0.055) / 1.055) ** 2.4
  for (const [isDark, track] of [[false, 242], [true, 48]]) {
    assert.equal(statisticsChartColor(0, 1, isDark), statisticsChartColor(0, 2, isDark))
    const gray = Number.parseInt(statisticsChartColor(1, 2, isDark).slice(1, 3), 16)
    const [darker, lighter] = [track, gray].sort((first, second) => first - second)
    assert.ok((luminance(lighter) + 0.05) / (luminance(darker) + 0.05) >= 3)
  }
})
