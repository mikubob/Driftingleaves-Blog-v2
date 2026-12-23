export type BodyEdit = { body: string; start: number; end: number };
/** 正文编辑器顶部工具栏支持的 Markdown 快捷工具列表。 */
export const writingTools = [
  ['bold', '加粗'], ['heading', '标题'], ['list', '列表'], ['quote', '引用'],
  ['code', '代码'], ['link', '链接'], ['table', '表格'], ['emoji', '表情'],
] as const;

type WritingTool = (typeof writingTools)[number][0];

/**
 * 正文快捷编辑
 * 将 Markdown 标记应用到选区或所在行，并返回更新后的正文和选区。
 */
export function applyWritingTool(edit: BodyEdit, tool: WritingTool): BodyEdit {
  const { body, start, end } = edit;
  // 1. 行级前缀工具作用于选区覆盖的全部整行，保留各行原有缩进。
  if (tool === 'heading' || tool === 'list' || tool === 'quote') {
    const prefix = tool === 'heading' ? '## ' : tool === 'list' ? '- ' : '> ';
    const first = start === 0 ? 0 : body.lastIndexOf('\n', start - 1) + 1;
    const lastBreak = body.indexOf('\n', Math.max(start, end - 1));
    const last = lastBreak < 0 ? body.length : lastBreak;
    const lines = body.slice(first, last).split('\n');
    const changed = lines.map((line) => {
      const indent = line.match(/^[\t ]*/)?.[0] ?? '';
      return indent + prefix + line.slice(indent.length);
    }).join('\n');
    const cursor = first + changed.length;
    return { body: body.slice(0, first) + changed + body.slice(last), start: cursor, end: cursor };
  }

  // 2. 行内或块级包裹工具按当前选区拼接前后缀，并将光标定位到插入内容末尾。
  const selected = body.slice(start, end);
  let before = '';
  let text = selected;
  let after = '';
  switch (tool) {
    case 'bold':
      before = '**';
      after = '**';
      break;
    case 'code':
      before = (start === 0 || body[start - 1] === '\n' ? '' : '\n') + '\x60\x60\x60\n';
      after = '\n\x60\x60\x60' + (end === body.length || body[end] === '\n' ? '' : '\n');
      break;
    case 'link':
      before = '[';
      text ||= '链接';
      after = '](https://)';
      break;
    case 'table':
      before = (start === 0 ? '' : '\n\n') + '| ';
      text = '标题 | 标题 |\n| --- | --- |\n| 内容 | 内容 |';
      after = end === body.length ? '' : '\n\n';
      break;
    case 'emoji':
      text = selected + '😊';
      break;
  }
  const cursor = start + before.length + text.length;
  return { body: body.slice(0, start) + before + text + after + body.slice(end), start: cursor, end: cursor };
}
