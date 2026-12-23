/**
 * 操作按钮布局测试
 * 验证屏宽、字号和可用操作数量变化时的分行顺序。
 */
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { actionRows } from '../src/lib/action-layout.ts';

test('常见手机宽度下三个动作同排，权限减少动作后仍均分整行', () => {
  for (const width of [320, 360, 393, 412]) {
    for (const items of [[1], [1, 2], [1, 2, 3]]) {
      assert.deepEqual(actionRows(items, width, 1), [items]);
    }
  }
});

test('四个动作排成两行两列，更多动作保持顺序且不遗漏', () => {
  assert.deepEqual(actionRows([1, 2, 3, 4], 360, 1), [[1, 2], [3, 4]]);
  assert.deepEqual(actionRows([1, 2, 3, 4, 5], 360, 1), [[1, 2, 3], [4, 5]]);
  assert.deepEqual(actionRows([], 360, 1), []);
});

test('窄屏和系统大字体使用全宽单列，不截断动作', () => {
  assert.deepEqual(actionRows([1, 2, 3], 360, 1.3), [[1], [2], [3]]);
  assert.deepEqual(actionRows([1, 2, 3], 280, 1), [[1], [2], [3]]);
});
