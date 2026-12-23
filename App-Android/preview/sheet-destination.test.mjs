/**
 * 抽屉手势测试
 * 覆盖不同停靠位置、拖动距离和松手速度下的展开与关闭。
 */
import assert from 'node:assert/strict';
import test from 'node:test';

import { sheetDestination } from '../src/lib/sheet-destination.ts';

test('半屏向上展开，全屏轻拉回半屏，长拉才关闭', () => {
  assert.equal(sheetDestination(false, false, -36, 0, 800), 'expand');
  assert.equal(sheetDestination(false, true, 45, 0, 800), 'stay');
  assert.equal(sheetDestination(false, true, 46, 0, 800), 'collapse');
  assert.equal(sheetDestination(false, true, 361, 0, 800), 'dismiss');
});

test('紧凑确认抽屉不展开，快速下拉需达到最小位移才关闭', () => {
  assert.equal(sheetDestination(true, false, -120, 0, 800), 'stay');
  assert.equal(sheetDestination(true, false, 60, 1200, 800), 'stay');
  assert.equal(sheetDestination(true, false, 61, 1200, 800), 'dismiss');
});
