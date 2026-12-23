/**
 * 操作按钮分行
 * 按屏宽和字体缩放计算可用列数，尽量让各行的按钮数量接近。
 */
export function actionRows<T>(items: T[], width: number, fontScale: number): T[][] {
  if (items.length === 0) {
    return [];
  }

  const maxColumns = width / Math.max(1, fontScale) < 320 ? 1 : 3;
  const rowCount = Math.ceil(items.length / maxColumns);
  const columns = Math.ceil(items.length / rowCount);
  const rows: T[][] = [];
  for (let index = 0; index < items.length; index += columns) {
    rows.push(items.slice(index, index + columns));
  }
  return rows;
}
