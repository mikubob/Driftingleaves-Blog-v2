import type { ReviewQueue } from '@/constants/review-queues';
import { apiBaseUrl, nativeSession, parseReply, SessionError } from '@/lib/api-client';

export type ReviewNode = {
  commentId?: string;
  messageId?: string;
  articleId?: string;
  articleTitle?: string | null;
  parentId: string | null;
  author: { userId: string; nickname: string; avatar?: string | null } | null;
  articleAuthor?: boolean;
  siteAuthor?: boolean;
  siteAdmin?: boolean;
  content: string;
  status: number;
  isSecret?: number;
  createTime: string;
};
type ConversationPage = { root: ReviewNode; records: ReviewNode[]; totalPages: string };
export type AdminDiscussionPage = {
  page: number;
  pageSize: number;
  total: string;
  totalPages: string;
  records: ReviewNode[];
};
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
export type ReviewRevisionTarget = { id: string; revision: string };

/** 分页查询待审评论或留言队列。 */
export async function readReviewPage(generation: string, queue: ReviewQueue, page: number) {
  const json = await nativeSession().read(apiBaseUrl, generation, `review/${queue}?page=${page}`);
  const { data } = parseReply<ReviewPage>(json);
  if (!data || data.items?.page !== page || !Array.isArray(data.items.records)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 提取评论或留言节点的统一主键 ID。 */
export function reviewNodeId(node: ReviewNode) {
  return node.commentId ?? node.messageId;
}

/** 查询单条评论或留言详情、版本号及所属完整对话树。 */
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
    if (BigInt(data.totalPages) > 100000n) {
      throw new SessionError('PAGE_LIMIT_EXCEEDED');
    }
    nodes.set(reviewNodeId(data.root), data.root);
    for (const node of data.records) {
      nodes.set(reviewNodeId(node), node);
    }
    if (BigInt(page) >= BigInt(data.totalPages)) {
      break;
    }
  }
  // 3. 在列表中使用与审核版本配套的选中节点。
  nodes.set(id, selected);
  return { selected, revision, nodes: [...nodes.values()] };
}

/** 提交单条评论或留言的审核结果（1 通过 / 2 驳回）。 */
export async function submitReview(generation: string, queue: ReviewQueue, id: string, revision: string, status: 1 | 2) {
  parseReply(await nativeSession().submitReview(apiBaseUrl, generation, queue, id, revision, status));
}

/** 分页查询后台全部评论列表，支持状态、文章 ID、用户 ID 和父级 ID 筛选。 */
export async function readAdminComments(
  generation: string,
  params: {
    page: number;
    pageSize?: number;
    status?: 0 | 1 | 2 | null;
    articleId?: string;
    userId?: string;
    parentId?: '0';
  },
): Promise<AdminDiscussionPage> {
  const query = new URLSearchParams({
    page: String(params.page),
    pageSize: String(params.pageSize ?? 20),
  });
  if (params.status === 0 || params.status === 1 || params.status === 2) {
    query.set('status', String(params.status));
  }
  if (params.articleId?.trim()) query.set('articleId', params.articleId.trim());
  if (params.userId?.trim()) query.set('userId', params.userId.trim());
  if (params.parentId) query.set('parentId', params.parentId);
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/comments?${query.toString()}`,
    null,
    null,
  );
  const { data } = parseReply<AdminDiscussionPage>(raw);
  if (!data || !Array.isArray(data.records)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 分页查询后台全部留言列表，支持状态、私密标记、用户 ID、父级 ID 和时间筛选。 */
export async function readAdminMessages(
  generation: string,
  params: {
    page: number;
    pageSize?: number;
    status?: 0 | 1 | 2 | null;
    isSecret?: 0 | 1 | null;
    userId?: string;
    parentId?: '0';
    begin?: string;
    end?: string;
  },
): Promise<AdminDiscussionPage> {
  const query = new URLSearchParams({
    page: String(params.page),
    pageSize: String(params.pageSize ?? 20),
  });
  if (params.status === 0 || params.status === 1 || params.status === 2) {
    query.set('status', String(params.status));
  }
  if (params.isSecret === 0 || params.isSecret === 1) {
    query.set('isSecret', String(params.isSecret));
  }
  if (params.userId?.trim()) query.set('userId', params.userId.trim());
  if (params.parentId) query.set('parentId', params.parentId);
  if (params.begin) query.set('begin', params.begin);
  if (params.end) query.set('end', params.end);
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/messages?${query.toString()}`,
    null,
    null,
  );
  const { data } = parseReply<AdminDiscussionPage>(raw);
  if (!data || !Array.isArray(data.records)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 批量审核评论或留言，单条和批量共用同一接口。 */
export async function batchSubmitReview(
  generation: string,
  queue: ReviewQueue,
  items: readonly ReviewRevisionTarget[],
  status: 1 | 2,
): Promise<ReviewRevisionTarget[]> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    `/${queue}/batch-review`,
    JSON.stringify({ items, status }),
    null,
  );
  const { data } = parseReply<{ items?: ReviewRevisionTarget[] }>(raw);
  if (!data || !Array.isArray(data.items)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data.items;
}

/** 批量删除评论或留言分支（含全部子回复），单条同样走此接口。 */
export async function batchDeleteDiscussion(
  generation: string,
  queue: ReviewQueue,
  ids: readonly string[],
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    `/${queue}/batch-delete`,
    JSON.stringify({ ids }),
    null,
  );
  parseReply(raw);
}

/** 顺序读取所选评论或留言的最新版本，用于批量审核。 */
export async function prepareReviewBatchItems(
  generation: string,
  queue: ReviewQueue,
  ids: readonly string[],
  shouldCancel?: () => boolean,
): Promise<ReviewRevisionTarget[]> {
  const unique = Array.from(new Set(ids));
  if (unique.length === 0 || unique.length > 100) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const items: ReviewRevisionTarget[] = [];
  for (const id of unique) {
    if (shouldCancel?.()) {
      throw new SessionError('ABORTED');
    }
    const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', `/${queue}/${id}`, null, null);
    const { revision } = parseReply<ReviewNode>(raw);
    if (!revision) {
      throw new SessionError('INVALID_RESPONSE');
    }
    items.push({ id, revision });
  }
  return items;
}

/** 在后台直接回复指定留言。 */
export async function replyToMessage(generation: string, id: string, content: string) {
  parseReply(await nativeSession().replyToMessage(apiBaseUrl, generation, id, content), 201);
}
