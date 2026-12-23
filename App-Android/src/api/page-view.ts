/**
 * 浏览记录接口
 * 按条件查询和清理访问明细，清理会影响依赖明细的统计报表。
 */
import type { SiteCode } from '@/api/statistics';
import { apiBaseUrl, nativeSession, parseReply, SessionError } from '@/lib/api-client';

export type PageViewItem = {
  viewId: string;
  visitorId: string | null;
  userId: string | null;
  articleId: string | null;
  siteCode: string;
  pagePath: string;
  pageTitle: string | null;
  referer: string | null;
  ipAddress: string | null;
  userAgent: string | null;
  viewTime?: string;
};

export type PageViewPage = {
  page: number;
  pageSize: number;
  total: string;
  totalPages: string;
  records: PageViewItem[];
};

const ID_PATTERN = /^[1-9]\d{0,18}$/;

function isValidId(value: unknown): value is string {
  return typeof value === 'string' && ID_PATTERN.test(value);
}

function isValidPageView(value: unknown): value is PageViewItem {
  if (!value || typeof value !== 'object') return false;
  const row = value as Partial<PageViewItem>;
  return isValidId(row.viewId) && typeof row.siteCode === 'string' && typeof row.pagePath === 'string';
}

/** 分页查询浏览记录明细。 */
export async function readPageViews(
  generation: string,
  params: {
    page: number;
    pageSize?: number;
    siteCode?: SiteCode;
    visitorId?: string;
    userId?: string;
    articleId?: string;
    pagePath?: string;
    referer?: string;
    begin?: string;
    end?: string;
  },
): Promise<PageViewPage> {
  const query = new URLSearchParams({
    page: String(params.page),
    pageSize: String(params.pageSize ?? 20),
  });
  if (params.siteCode) query.set('siteCode', params.siteCode);
  if (params.visitorId?.trim()) query.set('visitorId', params.visitorId.trim());
  if (params.userId?.trim()) query.set('userId', params.userId.trim());
  if (params.articleId?.trim()) query.set('articleId', params.articleId.trim());
  if (params.pagePath?.trim()) query.set('pagePath', params.pagePath.trim());
  if (params.referer?.trim()) query.set('referer', params.referer.trim());
  if (params.begin?.trim()) query.set('begin', params.begin.trim());
  if (params.end?.trim()) query.set('end', params.end.trim());

  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/page-views?${query.toString()}`,
    null,
  );
  const { data } = parseReply<PageViewPage>(raw);
  if (!data || !Array.isArray(data.records) || !data.records.every(isValidPageView)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 批量清理浏览记录明细（影响基于明细的 PV/UV 报表，不回退文章累计阅读数）。 */
export async function batchDeletePageViews(generation: string, ids: readonly string[]): Promise<void> {
  const unique = Array.from(new Set(ids));
  if (unique.length === 0 || unique.length > 100 || !unique.every(isValidId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/page-views/batch-delete',
    JSON.stringify({ ids: unique }),
  );
  parseReply(raw);
}
