import type { ManualOrderItem } from '@/components/manual-order-sheet';
import { apiBaseUrl, nativeSession, parseReply, SessionError } from '@/lib/api-client';

export type LinkStatus = 0 | 1 | 2;
export type LinkSource = 'APPLICATION' | 'ADMIN' | 'UNKNOWN';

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

export type LinkRevisionTarget = { id: string; revision: string };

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

  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', `/links?${query.toString()}`, null, null);
  const { data } = parseReply<LinkPage>(raw);
  if (!data || !Array.isArray(data.records) || !data.records.every(isValidLink)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 查询友链详情及 X-Revision（含来源与绑定申请人）。 */
export async function readLinkDetail(
  generation: string,
  linkId: string,
): Promise<{ link: LinkItem; revision: string }> {
  if (!isValidId(linkId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', `/links/${linkId}`, null, null);
  const { data, revision } = parseReply<LinkItem>(raw);
  if (!isValidLink(data) || !revision) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { link: data, revision };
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
    null,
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

/** 更新友链资料及申请人绑定，携带 If-Revision。 */
export async function updateLink(
  generation: string,
  linkId: string,
  revision: string,
  payload: LinkUpdatePayload,
): Promise<{ link: LinkItem; revision: string }> {
  if (!isValidId(linkId) || !revision) {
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
    revision,
  );
  const { data, revision: nextRevision } = parseReply<LinkItem>(raw);
  if (!isValidLink(data) || !nextRevision) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { link: data, revision: nextRevision };
}

/** 批量切换友链状态（0待审 / 1展示 / 2驳回下架）。 */
export async function batchUpdateLinkStatus(
  generation: string,
  items: readonly LinkRevisionTarget[],
  status: LinkStatus,
): Promise<LinkRevisionTarget[]> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/links/batch-status',
    JSON.stringify({ items, status }),
    null,
  );
  const { data } = parseReply<{ items?: LinkRevisionTarget[] }>(raw);
  if (!data || !Array.isArray(data.items)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data.items;
}

/** 批量删除友链。 */
export async function batchDeleteLinks(generation: string, items: readonly LinkRevisionTarget[]): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/links/batch-delete',
    JSON.stringify({ items }),
    null,
  );
  parseReply(raw);
}

/** 顺序读取所选友链的最新版本。 */
export async function prepareLinkBatchItems(
  generation: string,
  ids: readonly string[],
  shouldCancel?: () => boolean,
): Promise<LinkRevisionTarget[]> {
  const unique = Array.from(new Set(ids));
  if (unique.length === 0 || unique.length > 100 || !unique.every(isValidId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const items: LinkRevisionTarget[] = [];
  for (const id of unique) {
    if (shouldCancel?.()) {
      throw new SessionError('ABORTED');
    }
    const { revision } = await readLinkDetail(generation, id);
    items.push({ id, revision });
  }
  return items;
}

/** 读取友链完整排序列表与 X-Revision。 */
export async function readLinkSortOrder(
  generation: string,
): Promise<{ items: ManualOrderItem[]; revision: string }> {
  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', '/links/sort-order', null, null);
  const { data, revision } = parseReply<ManualOrderItem[]>(raw);
  if (
    !revision ||
    !Array.isArray(data) ||
    !data.every((item) => isValidId(item?.id) && typeof item.label === 'string' && typeof item.sortOrder === 'number')
  ) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { items: data, revision };
}

/** 保存友链完整顺序与 If-Revision。 */
export async function saveLinkSortOrder(generation: string, ids: string[], revision: string): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/links/sort-order',
    JSON.stringify({ ids }),
    revision,
  );
  parseReply(raw);
}
