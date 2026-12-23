/**
 * 访客管理接口
 * 根据封禁有效期选择操作地址，封禁生效期间沿用原地址。
 */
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
  return isVisitorBlocked(row) ? row.blockedIpAddress : row.ipAddress;
}

/** 生效中的 IP 封禁记录必须先解封再删除统计记录。 */
export function canDeleteVisitor(row: Pick<VisitorItem, 'isBlocked' | 'blockedUntil'>): boolean {
  return !isVisitorBlocked(row);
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
  );
  const { data } = parseReply<VisitorPage>(raw);
  if (!data || !Array.isArray(data.records) || !data.records.every(isValidVisitor)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 查询访客详情。 */
export async function readVisitorDetail(
  generation: string,
  visitorId: string,
): Promise<{ visitor: VisitorItem }> {
  if (!isValidId(visitorId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/visitors/${visitorId}`,
    null,
  );
  const { data } = parseReply<VisitorItem>(raw);
  if (!isValidVisitor(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { visitor: data };
}

/** 按选中的访客 ID 提交封禁或解封。 */
function restrictionTargets(visitors: readonly VisitorItem[]) {
  const ids = visitors.map((visitor) => visitor.visitorId);
  return { ids };
}

/** 批量封禁访客 IP，blockedUntil 为 null 表示永久封禁。 */
export async function batchBlockVisitors(
  generation: string,
  visitors: readonly VisitorItem[],
  blockedUntil: string | null,
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/visitors/batch-block',
    JSON.stringify({ ...restrictionTargets(visitors), blockedUntil }),
  );
  parseReply(raw);
}

/** 批量解除访客封禁。 */
export async function batchUnblockVisitors(
  generation: string,
  visitors: readonly VisitorItem[],
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/visitors/batch-unblock',
    JSON.stringify(restrictionTargets(visitors)),
  );
  parseReply(raw);
}

/** 批量删除访客统计记录（浏览明细保留，visitorId 置空）。 */
export async function batchDeleteVisitors(
  generation: string,
  ids: readonly string[],
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/visitors/batch-delete',
    JSON.stringify({ ids }),
  );
  parseReply(raw);
}
