/** 按行均分按钮，四项使用两列，大字体使用单列。 */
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
