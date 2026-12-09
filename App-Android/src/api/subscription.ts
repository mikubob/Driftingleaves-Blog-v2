import { apiBaseUrl, nativeSession, parseReply, SessionError } from '@/lib/api-client';

export type SubscriptionStatus = 0 | 1 | 2;

export type SubscriptionItem = {
  subscriptionId: string;
  userId: string;
  email: string;
  status: SubscriptionStatus;
  verifiedAt: string | null;
  subscribeTime: string | null;
  unsubscribeTime: string | null;
  createTime?: string;
  updateTime?: string;
};

export type SubscriptionPage = {
  page: number;
  pageSize: number;
  total: string;
  totalPages: string;
  records: SubscriptionItem[];
};

export type SubscriptionRevisionTarget = { id: string; revision: string };

const ID_PATTERN = /^[1-9]\d{0,18}$/;

function isValidId(value: unknown): value is string {
  return typeof value === 'string' && ID_PATTERN.test(value);
}

function isValidSubscription(value: unknown): value is SubscriptionItem {
  if (!value || typeof value !== 'object') return false;
  const row = value as Partial<SubscriptionItem>;
  return (
    isValidId(row.subscriptionId) &&
    isValidId(row.userId) &&
    typeof row.email === 'string' &&
    (row.status === 0 || row.status === 1 || row.status === 2)
  );
}

/** 分页查询邮件订阅列表，支持邮箱、用户 ID 和状态筛选。 */
export async function readSubscriptions(
  generation: string,
  params: { page: number; pageSize?: number; email?: string; userId?: string; status?: SubscriptionStatus | null },
): Promise<SubscriptionPage> {
  const query = new URLSearchParams({
    page: String(params.page),
    pageSize: String(params.pageSize ?? 20),
  });
  if (params.email?.trim()) query.set('email', params.email.trim());
  if (params.userId?.trim()) query.set('userId', params.userId.trim());
  if (params.status === 0 || params.status === 1 || params.status === 2) {
    query.set('status', String(params.status));
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/rss-subscriptions?${query.toString()}`,
    null,
    null,
  );
  const { data } = parseReply<SubscriptionPage>(raw);
  if (!data || !Array.isArray(data.records) || !data.records.every(isValidSubscription)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 查询邮件订阅详情及 X-Revision。 */
export async function readSubscriptionDetail(
  generation: string,
  subscriptionId: string,
): Promise<{ subscription: SubscriptionItem; revision: string }> {
  if (!isValidId(subscriptionId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/rss-subscriptions/${subscriptionId}`,
    null,
    null,
  );
  const { data, revision } = parseReply<SubscriptionItem>(raw);
  if (!isValidSubscription(data) || !revision) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { subscription: data, revision };
}

/** 批量切换邮件订阅状态（1 已订阅 / 2 已退订）。 */
export async function batchUpdateSubscriptionStatus(
  generation: string,
  items: readonly SubscriptionRevisionTarget[],
  status: 1 | 2,
): Promise<SubscriptionRevisionTarget[]> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/rss-subscriptions/batch-status',
    JSON.stringify({ items, status }),
    null,
  );
  const { data } = parseReply<{ items?: SubscriptionRevisionTarget[] }>(raw);
  if (!data || !Array.isArray(data.items)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data.items;
}

/** 批量删除邮件订阅。 */
export async function batchDeleteSubscriptions(
  generation: string,
  items: readonly SubscriptionRevisionTarget[],
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/rss-subscriptions/batch-delete',
    JSON.stringify({ items }),
    null,
  );
  parseReply(raw);
}

/** 顺序读取所选订阅的最新版本。 */
export async function prepareSubscriptionBatchItems(
  generation: string,
  ids: readonly string[],
  shouldCancel?: () => boolean,
): Promise<SubscriptionRevisionTarget[]> {
  const unique = Array.from(new Set(ids));
  if (unique.length === 0 || unique.length > 100 || !unique.every(isValidId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const items: SubscriptionRevisionTarget[] = [];
  for (const id of unique) {
    if (shouldCancel?.()) {
      throw new SessionError('ABORTED');
    }
    const { revision } = await readSubscriptionDetail(generation, id);
    items.push({ id, revision });
  }
  return items;
}
