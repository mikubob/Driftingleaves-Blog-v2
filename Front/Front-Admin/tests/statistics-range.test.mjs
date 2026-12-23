/**
 * 统计日期范围测试
 * 覆盖不存在的日期、闰日和十年查询上限。
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { validStatisticsRange } from '../src/utils/format.js'

test('报表日期必须真实有效，首尾最多 10 年', () => {
  assert.equal(validStatisticsRange('2024-02-29', '2024-02-29'), true)
  assert.equal(validStatisticsRange('2024-01-01', '2025-01-01'), true)
  for (const [begin, end] of [
    ['2016-12-09', '2026-12-09'],
    ['2024-03-01', '2024-02-29'],
    ['2026-02-30', '2026-03-02'],
    ['invalid', '2026-03-02'],
    [null, '2026-03-02'],
    ['', '2026-03-02'],
    ['0999-12-31', '0999-12-31'],
  ]) {
    assert.equal(validStatisticsRange(begin, end), false)
  }
  assert.equal(validStatisticsRange('1000-01-01', '1000-01-01'), true)
})

test('支持五年查询、十年上限和闰日起始日期', () => {
  assert.equal(validStatisticsRange('2021-12-01', '2026-12-08'), true)
  assert.equal(validStatisticsRange('2016-12-09', '2026-12-08'), true)
  assert.equal(validStatisticsRange('2016-12-09', '2026-12-09'), false)
  assert.equal(validStatisticsRange('2024-02-29', '2034-02-27'), true)
  assert.equal(validStatisticsRange('2024-02-29', '2034-02-28'), false)
  assert.equal(validStatisticsRange('9999-12-31', '9999-12-31'), true)
})
