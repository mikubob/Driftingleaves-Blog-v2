/**
 * 博客内容展示测试
 * 检查大整数动画的精度和文章过滤器对链接及附件的处理。
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'
import xss from 'xss'
import { createPreviewFilter } from '../src/utils/markdown.js'
import { interpolateCount } from '../src/utils/format.js'

test('滚动计数在安全整数范围外仍精确，支持递增、递减和中途切换', () => {
  const max = '9223372036854775807'
  const previous = '9223372036854775805'
  assert.equal(interpolateCount('0', max, 0), '0')
  assert.equal(interpolateCount(previous, max, 0.5), '9223372036854775806')
  assert.equal(interpolateCount(max, previous, 0.5), '9223372036854775806')
  assert.equal(interpolateCount(max, '0', 1), '0')
  assert.equal(interpolateCount('0', max, 1), max)
})

test('文章过滤保留正常链接、代码、任务项，拒绝危险协议、事件和私密附件', () => {
  const filter = createPreviewFilter(xss)
  const result = filter.process([
    '<a href="https://example.org/a">链接</a><pre data-code-source="abc">abc</pre>',
    '<img src="/api/v1/blog/articles/1/files/2/content" onerror="alert(1)">',
    '<input type="password" checked><script>alert(2)</script>',
    '<img src="/api/v1/%61dmin/files/1"><img src="https://user:pass@example.org/x">',
    '<a href="java&#x73;cript:alert(1)">x</a><svg onload="alert(1)"></svg>',
  ].join(''))
  assert.match(result, /href="https:\/\/example.org\/a"/)
  assert.match(result, /data-code-source="abc"/)
  assert.match(result, /src="\/api\/v1\/blog\/articles\/1\/files\/2\/content"/)
  assert.match(result, /type="checkbox" disabled checked/)
  assert.doesNotMatch(result, /password|alert|script|onerror|onload|dmin|user:pass/)
})
