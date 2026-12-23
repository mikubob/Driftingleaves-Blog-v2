/**
 * 待审核队列
 * 将评论和留言的队列标识与页面标题、强调色对应起来。
 */
export const reviewQueues = [
  { queue: 'comments', label: '评论', title: '待审评论', accent: 'comment', accentBackground: 'commentSoft' },
  { queue: 'messages', label: '留言', title: '待审留言', accent: 'message', accentBackground: 'messageSoft' },
] as const;

export type ReviewQueue = (typeof reviewQueues)[number]['queue'];
