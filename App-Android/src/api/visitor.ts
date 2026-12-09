import { apiBaseUrl, nativeSession, parseReply, SessionError } from '@/lib/api-client';

export type VisitorItem = {
  visitorId: string;
  fingerprint: string;
  ipAddress: string | null;
  userAgent: string | null;
  country: string | null;
  province: string | null;
  city: string | null;
  totalViews: string;
  isBlocked: 0 | 1;
  blockedUntil: string | null;
  blockedIpAddress: string | null;
  firstVisitTime?: string;
  lastVisitTime?: string;
  createTime?: string;
  updateTime?: string;
};

export type VisitorPage = {
  page: number;
  pageSize: number;
  total: string;
  totalPages: string;
  records: VisitorItem[];
};

export type VisitorRevisionTarget = { id: string; revision: string };

const ID_PATTERN = /^[1-9]\d{0,18}$/;

function isValidId(value: unknown): value is string {
  return typeof value === 'string' && ID_PATTERN.test(value);
}

function isValidVisitor(value: unknown): value is VisitorItem {
  if (!value || typeof value !== 'object') return false;
  const row = value as Partial<VisitorItem>;
  return (
    isValidId(row.visitorId) &&
    typeof row.fingerprint === 'string' &&
    (row.isBlocked === 0 || row.isBlocked === 1) &&
    typeof row.totalViews === 'string'
  );
}

/** 判断访客当前是否处于生效中的封禁状态。 */
export function isVisitorBlocked(row: Pick<VisitorItem, 'isBlocked' | 'blockedUntil'>): boolean {
  if (row.isBlocked !== 1) return false;
  if (!row.blockedUntil) return true;
  return new Date(row.blockedUntil).getTime() > Date.now();
}

/** 存在生效中的封禁时沿用原封禁地址，否则使用最近访问 IP。 */
export function visitorBlockTarget(row: Pick<VisitorItem, 'isBlocked' | 'blockedUntil' | 'blockedIpAddress' | 'ipAddress'>): string | null {
  return (isVisitorBlocked(row) && row.blockedIpAddress) || row.ipAddress || null;
}

/** 生效中的 IP 封禁记录必须先解封再删除统计记录。 */
export function canDeleteVisitor(row: Pick<VisitorItem, 'isBlocked' | 'blockedUntil' | 'blockedIpAddress'>): boolean {
  return !row.blockedIpAddress || !isVisitorBlocked(row);
}

/** 分页查询访客列表。 */
export async function readVisitors(
  generation: string,
  params: {
    page: number;
    pageSize?: number;
    country?: string;
    province?: string;
    city?: string;
    isBlocked?: 0 | 1 | null;
  },
): Promise<VisitorPage> {
  const query = new URLSearchParams({
    page: String(params.page),
    pageSize: String(params.pageSize ?? 20),
  });
  if (params.country?.trim()) query.set('country', params.country.trim());
  if (params.province?.trim()) query.set('province', params.province.trim());
  if (params.city?.trim()) query.set('city', params.city.trim());
  if (params.isBlocked === 0 || params.isBlocked === 1) {
    query.set('isBlocked', String(params.isBlocked));
  }

  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/visitors?${query.toString()}`,
    null,
    null,
  );
  const { data } = parseReply<VisitorPage>(raw);
  if (!data || !Array.isArray(data.records) || !data.records.every(isValidVisitor)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 查询访客详情与 X-Revision。 */
export async function readVisitorDetail(
  generation: string,
  visitorId: string,
): Promise<{ visitor: VisitorItem; revision: string }> {
  if (!isValidId(visitorId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/visitors/${visitorId}`,
    null,
    null,
  );
  const { data, revision } = parseReply<VisitorItem>(raw);
  if (!isValidVisitor(data) || !revision) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { visitor: data, revision };
}

/** 批量封禁访客 IP，blockedUntil 为 null 表示永久封禁。 */
export async function batchBlockVisitors(
  generation: string,
  items: readonly VisitorRevisionTarget[],
  blockedUntil: string | null,
): Promise<VisitorRevisionTarget[]> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/visitors/batch-block',
    JSON.stringify({ items, blockedUntil }),
    null,
  );
  const { data } = parseReply<{ items?: VisitorRevisionTarget[] }>(raw);
  if (!data || !Array.isArray(data.items)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data.items;
}

/** 批量解除访客封禁。 */
export async function batchUnblockVisitors(
  generation: string,
  items: readonly VisitorRevisionTarget[],
): Promise<VisitorRevisionTarget[]> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/visitors/batch-unblock',
    JSON.stringify({ items }),
    null,
  );
  const { data } = parseReply<{ items?: VisitorRevisionTarget[] }>(raw);
  if (!data || !Array.isArray(data.items)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data.items;
}

/** 批量删除访客统计记录（浏览明细保留，visitorId 置空）。 */
export async function batchDeleteVisitors(
  generation: string,
  items: readonly VisitorRevisionTarget[],
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/visitors/batch-delete',
    JSON.stringify({ items }),
    null,
  );
  parseReply(raw);
}

/** 顺序读取所选访客的最新详情和版本，支持按目标状态校验。 */
export async function prepareVisitorBatchItems(
  generation: string,
  ids: readonly string[],
  shouldCancel?: () => boolean,
): Promise<{ items: VisitorRevisionTarget[]; details: VisitorItem[] }> {
  const unique = Array.from(new Set(ids));
  if (unique.length === 0 || unique.length > 100 || !unique.every(isValidId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const items: VisitorRevisionTarget[] = [];
  const details: VisitorItem[] = [];
  for (const id of unique) {
    if (shouldCancel?.()) {
      throw new SessionError('ABORTED');
    }
    const { visitor, revision } = await readVisitorDetail(generation, id);
    items.push({ id, revision });
    details.push(visitor);
  }
  return { items, details };
}
