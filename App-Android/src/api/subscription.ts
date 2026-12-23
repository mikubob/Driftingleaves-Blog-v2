/**
 * 邮件订阅接口
 * 按邮箱、用户和状态筛选订阅记录，支持批量变更状态与删除。
 */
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
  );
  const { data } = parseReply<SubscriptionPage>(raw);
  if (!data || !Array.isArray(data.records) || !data.records.every(isValidSubscription)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 查询邮件订阅详情。 */
export async function readSubscriptionDetail(
  generation: string,
  subscriptionId: string,
): Promise<{ subscription: SubscriptionItem }> {
  if (!isValidId(subscriptionId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/rss-subscriptions/${subscriptionId}`,
    null,
  );
  const { data } = parseReply<SubscriptionItem>(raw);
  if (!isValidSubscription(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { subscription: data };
}

/** 批量切换邮件订阅状态（1 已订阅 / 2 已退订）。 */
export async function batchUpdateSubscriptionStatus(
  generation: string,
  ids: readonly string[],
  status: 1 | 2,
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/rss-subscriptions/batch-status',
    JSON.stringify({ ids, status }),
  );
  parseReply(raw);
}

/** 批量删除邮件订阅。 */
export async function batchDeleteSubscriptions(
  generation: string,
  ids: readonly string[],
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/rss-subscriptions/batch-delete',
    JSON.stringify({ ids }),
  );
  parseReply(raw);
}
