/**
 * 友情链接接口
 * 按来源和申请人查询友链，支持审核、批量删除和手动排序。
 */
import type { ManualOrderItem } from '@/components/manual-order-sheet';
import { apiBaseUrl, nativeSession, parseReply, SessionError } from '@/lib/api-client';

export type LinkStatus = 0 | 1 | 2;
export type LinkSource = 'APPLICATION' | 'ADMIN';

export type LinkApplicant = {
  userId: string;
  nickname: string;
};

export type LinkItem = {
  linkId: string;
  linkName: string;
  url: string;
  avatar: string | null;
  description: string | null;
  sortOrder: number;
  status: LinkStatus;
  source: LinkSource;
  applicant: LinkApplicant | null;
  createTime?: string;
  updateTime?: string;
};

export type LinkPage = {
  page: number;
  pageSize: number;
  total: string;
  totalPages: string;
  records: LinkItem[];
};

export type LinkCreatePayload = {
  linkName: string;
  url: string;
  avatar: string | null;
  description: string | null;
  sortOrder: number;
  status: LinkStatus;
  applicantId?: string | null;
};

export type LinkUpdatePayload = {
  linkName: string;
  url: string;
  avatar: string | null;
  description: string | null;
  sortOrder: number;
  applicantId?: string | null;
};

const ID_PATTERN = /^[1-9]\d{0,18}$/;

function isValidId(value: unknown): value is string {
  return typeof value === 'string' && ID_PATTERN.test(value);
}

function isValidLink(value: unknown): value is LinkItem {
  if (!value || typeof value !== 'object') return false;
  const row = value as Partial<LinkItem>;
  return (
    isValidId(row.linkId) &&
    typeof row.linkName === 'string' &&
    typeof row.url === 'string' &&
    typeof row.sortOrder === 'number' &&
    (row.status === 0 || row.status === 1 || row.status === 2)
  );
}

/** 分页查询友链列表，支持关键词、状态、来源与申请人筛选。 */
export async function readLinks(
  generation: string,
  params: {
    page: number;
    pageSize?: number;
    keyword?: string;
    status?: LinkStatus | null;
    source?: LinkSource | null;
    applicantId?: string;
  },
): Promise<LinkPage> {
  const query = new URLSearchParams({
    page: String(params.page),
    pageSize: String(params.pageSize ?? 20),
  });
  if (params.keyword?.trim()) query.set('keyword', params.keyword.trim());
  if (params.status === 0 || params.status === 1 || params.status === 2) {
    query.set('status', String(params.status));
  }
  if (params.source) query.set('source', params.source);
  if (params.applicantId?.trim()) query.set('applicantId', params.applicantId.trim());

  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', `/links?${query.toString()}`, null);
  const { data } = parseReply<LinkPage>(raw);
  if (!data || !Array.isArray(data.records) || !data.records.every(isValidLink)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 查询友链详情（含来源与绑定申请人）。 */
export async function readLinkDetail(
  generation: string,
  linkId: string,
): Promise<{ link: LinkItem }> {
  if (!isValidId(linkId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', `/links/${linkId}`, null);
  const { data } = parseReply<LinkItem>(raw);
  if (!isValidLink(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { link: data };
}

/** 创建友链，可选绑定申请人账号。 */
export async function createLink(generation: string, payload: LinkCreatePayload): Promise<LinkItem> {
  const body: Record<string, unknown> = {
    linkName: payload.linkName,
    url: payload.url,
    avatar: payload.avatar,
    description: payload.description,
    sortOrder: payload.sortOrder,
    status: payload.status,
  };
  if (payload.applicantId !== undefined) {
    body.applicantId = payload.applicantId;
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/links',
    JSON.stringify(body),
  );
  const { data, location } = parseReply<LinkItem>(raw, 201);
  if (!isValidLink(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  if (location && location !== `/api/v1/admin/links/${data.linkId}`) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 更新友链资料及申请人绑定。 */
export async function updateLink(
  generation: string,
  linkId: string,
  payload: LinkUpdatePayload,
): Promise<{ link: LinkItem }> {
  if (!isValidId(linkId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  // 显式保留 avatar、description、sortOrder 满足后台完整替换校验。
  const body: Record<string, unknown> = {
    linkName: payload.linkName,
    url: payload.url,
    avatar: payload.avatar,
    description: payload.description,
    sortOrder: payload.sortOrder,
  };
  if (payload.applicantId !== undefined) {
    body.applicantId = payload.applicantId;
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    `/links/${linkId}`,
    JSON.stringify(body),
  );
  const { data } = parseReply<LinkItem>(raw);
  if (!isValidLink(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { link: data };
}

/** 批量切换友链状态（0待审 / 1展示 / 2驳回下架）。 */
export async function batchUpdateLinkStatus(
  generation: string,
  ids: readonly string[],
  status: LinkStatus,
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/links/batch-status',
    JSON.stringify({ ids, status }),
  );
  parseReply(raw);
}

/** 批量删除友链。 */
export async function batchDeleteLinks(generation: string, ids: readonly string[]): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/links/batch-delete',
    JSON.stringify({ ids }),
  );
  parseReply(raw);
}

/** 读取友链完整排序列表。 */
export async function readLinkSortOrder(
  generation: string,
): Promise<{ items: ManualOrderItem[] }> {
  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', '/links/sort-order', null);
  const { data } = parseReply<ManualOrderItem[]>(raw);
  if (
    !Array.isArray(data) ||
    !data.every((item) => isValidId(item?.id) && typeof item.label === 'string' && typeof item.sortOrder === 'number')
  ) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { items: data };
}

/** 保存友链完整顺序。 */
export async function saveLinkSortOrder(generation: string, ids: string[]): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/links/sort-order',
    JSON.stringify({ ids }),
  );
  parseReply(raw);
}
