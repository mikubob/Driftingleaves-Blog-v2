/**
 * 报表日期测试
 * 覆盖跨月、闰日、本地日期选择和十年查询上限。
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { validDateOnly } from '../src/lib/date-only.mjs'

import {
  statisticsDateFromPicker,
  statisticsPickerDate,
  utcStatisticsDate,
  validStatisticsRange,
} from '../src/features/statistics/statistics-range.ts'

test('七日预览按 UTC 计算首尾，跨月和闰日时仍包含今天', () => {
  const now = Date.parse('2024-03-03T00:05:00Z')
  assert.equal(utcStatisticsDate(0, now), '2024-03-03')
  assert.equal(utcStatisticsDate(-6, now), '2024-02-26')
})

test('原生日历选中的日期直接作为 UTC 报表日期', () => {
  const value = '2026-03-08'
  const pickerDate = statisticsPickerDate(value)
  assert.equal(pickerDate.getDate(), 8)
  assert.equal(pickerDate.getHours(), 12)
  assert.equal(statisticsDateFromPicker(pickerDate), value)
  assert.equal(statisticsDateFromPicker(new Date(2024, 1, 29)), '2024-02-29')
})

test('UTC 报表首尾均计入，接受同日及最多 10 年', () => {
  assert.equal(validStatisticsRange('2024-02-29', '2024-02-29'), true)
  assert.equal(validStatisticsRange('2024-01-01', '2025-01-01'), true)
  assert.equal(validStatisticsRange('2024-01-01', '2025-01-02'), true)
  assert.equal(validStatisticsRange('2024-03-01', '2024-02-29'), false)
  assert.equal(validStatisticsRange('2026-02-30', '2026-03-02'), false)
  assert.equal(validStatisticsRange('', '2026-03-02'), false)
  assert.equal(validStatisticsRange('0999-12-31', '0999-12-31'), false)
  assert.equal(validStatisticsRange('1000-01-01', '1000-01-01'), true)
})

test('建站日期拒绝无效日期，支持闰年和严格年月日格式', () => {
  assert.equal(validDateOnly('2024-02-29'), true)
  assert.equal(validDateOnly('2026-03-31'), true)
  assert.equal(validDateOnly('0001-01-01'), true)
  assert.equal(validDateOnly('2011-12-30'), true)
  for (const value of ['', '0000-01-01', '2026-02-29', '2026-02-30', '2026-13-01', '2026-3-01', 'invalid']) {
    assert.equal(validDateOnly(value), false)
  }
})

test('日期合法性不受设备跳过日历日的时区影响', () => {
  const originalTimezone = process.env.TZ
  try {
    process.env.TZ = 'Pacific/Apia'
    assert.equal(validDateOnly('2011-12-30'), true)
    assert.equal(validStatisticsRange('2011-12-30', '2011-12-30'), true)
  } finally {
    if (originalTimezone === undefined) delete process.env.TZ
    else process.env.TZ = originalTimezone
  }
})

test('支持五年查询、十年上限和闰日起始日期', () => {
  assert.equal(validStatisticsRange('2021-12-01', '2026-12-08'), true)
  assert.equal(validStatisticsRange('2016-12-09', '2026-12-08'), true)
  assert.equal(validStatisticsRange('2016-12-09', '2026-12-09'), false)
  assert.equal(validStatisticsRange('2024-02-29', '2034-02-27'), true)
  assert.equal(validStatisticsRange('2024-02-29', '2034-02-28'), false)
  assert.equal(validStatisticsRange('9999-12-31', '9999-12-31'), true)
})
