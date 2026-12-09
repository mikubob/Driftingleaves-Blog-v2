import { apiBaseUrl, nativeSession, parseReply, SessionError } from '@/lib/api-client';

export type SiteCode = '' | 'home' | 'blog' | 'cv';

export type StatisticsFilter = {
  begin: string;
  end: string;
  siteCode?: SiteCode;
};

export type StatisticsOverview = {
  pageViewCount: string;
  visitorCount: string;
  newVisitorCount: string;
  articleCount: string;
  publishedArticleCount: string;
  commentCount: string;
  messageCount: string;
  pendingCommentCount: string;
  pendingMessageCount: string;
};

export type ViewTrendRow = {
  date: string;
  granularity?: 'day' | 'month' | 'year';
  pageViewCount: string;
  visitorCount: string;
};

export type VisitorTrendRow = {
  date: string;
  granularity?: 'day' | 'month' | 'year';
  newVisitorCount: string;
  cumulativeNewVisitorCount: string;
};

export type ProvinceMetricRow = {
  province: string | null;
  visitorCount: string;
};

export type ArticleMetricRow = {
  articleId: string;
  title: string;
  slug: string;
  pageViewCount: string;
};

export type RefererMetricRow = {
  source: string;
  pageViewCount: string;
  visitorCount: string;
};

function buildQuery(params: Record<string, string | number | undefined>): string {
  const query = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== '') {
      query.set(key, String(value));
    }
  }
  const text = query.toString();
  return text ? `?${text}` : '';
}

function isCountString(value: unknown): value is string {
  return typeof value === 'string' && /^\d+$/.test(value);
}

/** 查询后台统计总览（支持 begin、end、siteCode）。 */
export async function readStatisticsOverview(
  generation: string,
  filter: StatisticsFilter,
): Promise<StatisticsOverview> {
  const query = buildQuery({ begin: filter.begin, end: filter.end, siteCode: filter.siteCode || undefined });
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/statistics/overview${query}`,
    null,
    null,
  );
  const { data } = parseReply<StatisticsOverview>(raw);
  if (
    !data ||
    !isCountString(data.pageViewCount) ||
    !isCountString(data.visitorCount) ||
    !isCountString(data.newVisitorCount) ||
    !isCountString(data.articleCount) ||
    !isCountString(data.publishedArticleCount) ||
    !isCountString(data.commentCount) ||
    !isCountString(data.messageCount) ||
    !isCountString(data.pendingCommentCount) ||
    !isCountString(data.pendingMessageCount)
  ) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 查询浏览量趋势，按服务端返回的 UTC 日、月或年周期展示。 */
export async function readViewTrend(
  generation: string,
  filter: StatisticsFilter,
): Promise<ViewTrendRow[]> {
  const query = buildQuery({ begin: filter.begin, end: filter.end, siteCode: filter.siteCode || undefined });
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/statistics/page-views${query}`,
    null,
    null,
  );
  const { data } = parseReply<ViewTrendRow[]>(raw);
  if (
    !Array.isArray(data) ||
    !data.every((row) => row && typeof row.date === 'string' && isCountString(row.pageViewCount) && isCountString(row.visitorCount))
  ) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 查询每日新访客趋势（UTC 自然日，支持 begin、end、siteCode）。 */
export async function readVisitorTrend(
  generation: string,
  filter: StatisticsFilter,
): Promise<VisitorTrendRow[]> {
  const query = buildQuery({ begin: filter.begin, end: filter.end, siteCode: filter.siteCode || undefined });
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/statistics/visitors${query}`,
    null,
    null,
  );
  const { data } = parseReply<VisitorTrendRow[]>(raw);
  if (
    !Array.isArray(data) ||
    !data.every(
      (row) =>
        row &&
        typeof row.date === 'string' &&
        isCountString(row.newVisitorCount) &&
        isCountString(row.cumulativeNewVisitorCount),
    )
  ) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 查询访客省份分布（支持 begin、end、siteCode）。 */
export async function readProvinceMetrics(
  generation: string,
  filter: StatisticsFilter,
): Promise<ProvinceMetricRow[]> {
  const query = buildQuery({ begin: filter.begin, end: filter.end, siteCode: filter.siteCode || undefined });
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/statistics/provinces${query}`,
    null,
    null,
  );
  const { data } = parseReply<ProvinceMetricRow[]>(raw);
  if (!Array.isArray(data) || !data.every((row) => row && isCountString(row.visitorCount))) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 查询文章访问排行（仅接受 begin、end、limit，不透传 siteCode）。 */
export async function readArticleMetrics(
  generation: string,
  params: { begin: string; end: string; limit?: number },
): Promise<ArticleMetricRow[]> {
  const query = buildQuery({ begin: params.begin, end: params.end, limit: params.limit ?? 10 });
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/statistics/articles${query}`,
    null,
    null,
  );
  const { data } = parseReply<ArticleMetricRow[]>(raw);
  if (
    !Array.isArray(data) ||
    !data.every(
      (row) =>
        row &&
        typeof row.articleId === 'string' &&
        typeof row.title === 'string' &&
        isCountString(row.pageViewCount),
    )
  ) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 查询访问来源排行（支持 begin、end、siteCode、limit）。 */
export async function readRefererMetrics(
  generation: string,
  params: StatisticsFilter & { limit?: number },
): Promise<RefererMetricRow[]> {
  const query = buildQuery({
    begin: params.begin,
    end: params.end,
    siteCode: params.siteCode || undefined,
    limit: params.limit ?? 10,
  });
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/statistics/referers${query}`,
    null,
    null,
  );
  const { data } = parseReply<RefererMetricRow[]>(raw);
  if (
    !Array.isArray(data) ||
    !data.every(
      (row) =>
        row &&
        typeof row.source === 'string' &&
        isCountString(row.pageViewCount) &&
        isCountString(row.visitorCount),
    )
  ) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}
