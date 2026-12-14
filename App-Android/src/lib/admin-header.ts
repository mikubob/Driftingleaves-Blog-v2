export const LARGE_TITLE_FADE_DISTANCE = 20;
export const SMALL_TITLE_FADE_DISTANCE = 24;
export const SMALL_TITLE_ENTER_OFFSET = 6;

/** 计算标题交接位置和实际可滚动的过渡距离，忽略两端回弹。 */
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
