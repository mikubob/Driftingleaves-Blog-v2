export const LARGE_TITLE_FADE_DISTANCE = 20;
export const SMALL_TITLE_FADE_DISTANCE = 24;
export const SMALL_TITLE_ENTER_OFFSET = 6;

/**
 * 导航标题滚动计算
 * 根据实际可滚动距离确定标题切换区间，忽略列表两端的回弹。
 */
export function getAdminHeaderScroll(
  offset: number,
  titleEnd: number,
  contentHeight: number,
  viewportHeight: number,
) {
  'worklet';

  const maxScroll = Math.max(0, contentHeight - viewportHeight);
  const scroll = Math.max(0, Math.min(offset, maxScroll));
  const canCollapse = titleEnd > 0 && viewportHeight > 0 && maxScroll >= titleEnd;

  return {
    scroll,
    titleEnd,
    canCollapse,
    collapsed: canCollapse && scroll >= titleEnd,
    largeFadeStart: Math.max(0, titleEnd - LARGE_TITLE_FADE_DISTANCE),
    smallFadeEnd: Math.min(maxScroll, titleEnd + SMALL_TITLE_FADE_DISTANCE),
  };
}
