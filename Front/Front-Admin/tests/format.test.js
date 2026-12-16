import assert from 'node:assert/strict'
import { test } from 'node:test'
import { formatTime } from '../src/utils/format.js'

test('UTC 时间按本地时区显示，缺失或无效时间显示占位符', () => {
  const local = new Date(2026, 2, 5, 9, 8)
  assert.equal(formatTime(local.toISOString()), '2026/3/5 09:08')
  assert.equal(formatTime(null), '—')
  assert.equal(formatTime('invalid'), '—')
})
