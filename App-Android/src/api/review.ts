import type { ReviewQueue } from '@/constants/review-queues';
import { apiBaseUrl, nativeSession, parseReply, SessionError } from '@/lib/api-client';

export type ReviewNode = {
  commentId?: string;
  messageId?: string;
  parentId: string | null;
  author: { userId: string; nickname: string } | null;
  content: string;
  status: number;
  isSecret?: number;
  createTime: string;
};
type ConversationPage = { root: ReviewNode; records: ReviewNode[]; totalPages: string };
export type ReviewItem = {
  id: string;
  createTime: string;
  nickname: string | null;
  avatar: string | null;
  preview: string | null;
  secret: boolean;
};
export type ReviewPage = {
  scope: 'ALL' | 'SELF';
  canReview: boolean;
  items: { page: number; pageSize: number; total: string; totalPages: string; records: ReviewItem[] };
};

export async function readReviewPage(generation: string, queue: ReviewQueue, page: number) {
  const json = await nativeSession().read(apiBaseUrl, generation, `review/${queue}?page=${page}`);
  const { data } = parseReply<ReviewPage>(json);
  if (!data || data.items?.page !== page || !Array.isArray(data.items.records)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

export function reviewNodeId(node: ReviewNode) {
  return node.commentId ?? node.messageId;
}

export async function readReviewDetail(generation: string, queue: ReviewQueue, id: string) {
  // 1. 读取选中节点及其版本，供后续审核提交。
  const native = nativeSession();
  const path = `review/${queue}/${id}` as const;
  const { data: selected, revision } = parseReply<ReviewNode>(await native.read(apiBaseUrl, generation, path));
  if (!selected || reviewNodeId(selected) !== id || !revision) {
    throw new SessionError('INVALID_RESPONSE');
  }

  // 2. 按页读取整组对话，用节点 ID 合并各页的记录。
  const nodes = new Map<string | undefined, ReviewNode>();
  for (let page = 1; page <= 100000; page++) {
    const { data } = parseReply<ConversationPage>(
      await native.read(apiBaseUrl, generation, `${path}/conversation?page=${page}`)
    );
    if (!data?.root || !Array.isArray(data.records)) {
      throw new SessionError('INVALID_RESPONSE');
    }
    nodes.set(reviewNodeId(data.root), data.root);
    for (const node of data.records) {
      nodes.set(reviewNodeId(node), node);
    }
    if (page >= Number(data.totalPages)) {
      break;
    }
  }
  // 3. 在列表中使用与审核版本配套的选中节点。
  nodes.set(id, selected);
  return { selected, revision, nodes: [...nodes.values()] };
}

export async function submitReview(generation: string, queue: ReviewQueue, id: string, revision: string, status: 1 | 2) {
  parseReply(await nativeSession().submitReview(apiBaseUrl, generation, queue, id, revision, status));
}

export async function replyToMessage(generation: string, id: string, content: string) {
  parseReply(await nativeSession().replyToMessage(apiBaseUrl, generation, id, content), 201);
}
