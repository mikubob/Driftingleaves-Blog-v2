/** 根据抽屉当前停靠点、拖动距离和速度判断松手后的去向。 */
export function sheetDestination(compact: boolean, expanded: boolean, dy: number, velocityY: number, height: number) {
  'worklet';
  if (!compact && expanded) {
    if (dy > height * 0.45 || (velocityY > 1500 && dy > 160)) return 'dismiss';
    if (dy > 45) return 'collapse';
    return 'stay';
  }
  if (dy > Math.min(200, height * 0.25) || (velocityY > 1100 && dy > 60)) return 'dismiss';
  if (!compact && dy < -35) return 'expand';
  return 'stay';
}
