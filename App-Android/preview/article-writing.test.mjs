/**
 * 写作工具测试
 * 检查中文选区、行首缩进和插入标记后的光标位置。
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'

import { applyWritingTool } from '../src/features/articles/article-writing.ts'

test('加粗选中的中文并恢复到结束标记前', () => {
  assert.deepEqual(applyWritingTool({ body: '山中笔记', start: 1, end: 3 }, 'bold'), {
    body: '山**中笔**记',
    start: 5,
    end: 5,
  })
  assert.deepEqual(applyWritingTool({ body: '', start: 0, end: 0 }, 'bold'), {
    body: '****',
    start: 2,
    end: 2,
  })
})

test('列表处理选区覆盖的整行并保留缩进', () => {
  const edit = { body: '一行\n  二行\n三行', start: 1, end: 8 }
  assert.deepEqual(applyWritingTool(edit, 'list'), {
    body: '- 一行\n  - 二行\n三行',
    start: 11,
    end: 11,
  })
})
