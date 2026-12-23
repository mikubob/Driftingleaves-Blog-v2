/**
 * 导航标题切换测试
 * 覆盖长短列表、回弹和可滚动距离不足时的标题交接。
 */
import assert from 'node:assert/strict';
import { test } from 'node:test';

import { getAdminHeaderScroll } from '../src/lib/admin-header.ts';

test('长列表在大标题底边交接，淡入和淡出区间互不重叠', () => {
  const measure = (offset) => getAdminHeaderScroll(offset, 64, 980, 600);

  assert.deepEqual(measure(63), {
    scroll: 63,
    titleEnd: 64,
    canCollapse: true,
    collapsed: false,
    largeFadeStart: 44,
    smallFadeEnd: 88,
  });
  assert.equal(measure(64).collapsed, true);
  assert.equal(measure(88).collapsed, true);
  assert.equal(measure(63).collapsed, false);
});

test('短列表无法交接，上下回弹只使用实际滚动范围', () => {
  assert.equal(getAdminHeaderScroll(100, 64, 663, 600).collapsed, false);
  assert.equal(getAdminHeaderScroll(100, 64, 663, 600).canCollapse, false);
  assert.equal(getAdminHeaderScroll(100, 64, 663, 600).scroll, 63);
  assert.equal(getAdminHeaderScroll(-20, 64, 980, 600).scroll, 0);
  assert.equal(getAdminHeaderScroll(-20, 64, 980, 600).collapsed, false);
  assert.equal(getAdminHeaderScroll(40, 64, 580, 600).scroll, 0);
});

test('可滚动余量不足时缩短小标题淡入区间，到底完成交接', () => {
  const measure = (offset, remaining) => getAdminHeaderScroll(offset, 64, 664 + remaining, 600);

  assert.equal(measure(64, 0).collapsed, true);
  assert.equal(measure(64, 0).smallFadeEnd, 64);
  assert.equal(measure(63, 2).collapsed, false);
  assert.equal(measure(66, 2).collapsed, true);
  assert.equal(measure(66, 2).smallFadeEnd, 66);
});

test('布局变化后按当前尺寸判断标题位置与滚动余量', () => {
  assert.equal(getAdminHeaderScroll(100, 0, 900, 600).canCollapse, false);
  assert.equal(getAdminHeaderScroll(100, 64, 900, 0).canCollapse, false);
  assert.equal(getAdminHeaderScroll(100, 64, 900, 600).collapsed, true);
  assert.equal(getAdminHeaderScroll(100, 120, 900, 600).collapsed, false);
  assert.equal(getAdminHeaderScroll(100, 64, 620, 600).collapsed, false);
});
