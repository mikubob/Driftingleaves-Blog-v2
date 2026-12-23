/**
 * 时间筛选测试
 * 检查本地时间换算、夏令时重复时段和无效区间。
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'

import { dateTimeRangeError, pickerTimeToUtc } from '../src/lib/date-time-range.ts'

test('将本机选择保留为同一 UTC 分钟，包括夏令时重复时段', () => {
  assert.equal(pickerTimeToUtc(new Date('2026-12-10T00:20:59.999+08:00')), '2026-12-09T16:20:00.000Z')
  const first = pickerTimeToUtc(new Date('2026-11-01T01:30:59-04:00'))
  const second = pickerTimeToUtc(new Date('2026-11-01T01:30:59-05:00'))
  assert.equal(first, '2026-11-01T05:30:00.000Z')
  assert.equal(second, '2026-11-01T06:30:00.000Z')
  assert.equal(dateTimeRangeError({ begin: first, end: second }), '')
})

test('接受空范围和单侧边界，拒绝相等、倒序和无效日历日期', () => {
  const begin = '2026-12-09T16:20:00.000Z'
  const end = '2026-12-09T16:21:00.000Z'
  assert.equal(dateTimeRangeError({ begin: '', end: '' }), '')
  assert.equal(dateTimeRangeError({ begin, end: '' }), '')
  assert.equal(dateTimeRangeError({ begin: '', end }), '')
  assert.match(dateTimeRangeError({ begin, end: begin }), /晚于/)
  assert.match(dateTimeRangeError({ begin: end, end: begin }), /晚于/)
  assert.match(dateTimeRangeError({ begin: '2026-02-30T00:00:00.000Z', end }), /有效/)
})
