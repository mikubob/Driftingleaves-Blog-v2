import type { ManualOrderItem } from '@/components/manual-order-sheet';
import { apiBaseUrl, nativeSession, parseReply, SessionError } from '@/lib/api-client';

export type SocialStatus = 0 | 1;

export type SocialLinkItem = {
  socialId: string;
  name: string;
  icon: string | null;
  url: string;
  sortOrder: number;
  status: SocialStatus;
  createTime?: string;
  updateTime?: string;
};

export type SocialLinkPage = {
  page: number;
  pageSize: number;
  total: string;
  totalPages: string;
  records: SocialLinkItem[];
};

export type SocialLinkCreatePayload = {
  name: string;
  icon: string | null;
  url: string;
  sortOrder: number;
  status: SocialStatus;
};

export type SocialLinkUpdatePayload = {
  name: string;
  icon: string | null;
  url: string;
  sortOrder: number;
};

export type SocialRevisionTarget = { id: string; revision: string };

const ID_PATTERN = /^[1-9]\d{0,18}$/;

function isValidId(value: unknown): value is string {
  return typeof value === 'string' && ID_PATTERN.test(value);
}

function isValidSocialLink(value: unknown): value is SocialLinkItem {
  if (!value || typeof value !== 'object') return false;
  const row = value as Partial<SocialLinkItem>;
  return (
    isValidId(row.socialId) &&
    typeof row.name === 'string' &&
    typeof row.url === 'string' &&
    typeof row.sortOrder === 'number' &&
    (row.status === 0 || row.status === 1)
  );
}

/** 分页查询社交链接列表。 */
export async function readSocialLinks(
  generation: string,
  params: { page: number; pageSize?: number; keyword?: string; status?: SocialStatus | null },
): Promise<SocialLinkPage> {
  const query = new URLSearchParams({
    page: String(params.page),
    pageSize: String(params.pageSize ?? 20),
  });
  if (params.keyword?.trim()) query.set('keyword', params.keyword.trim());
  if (params.status === 0 || params.status === 1) query.set('status', String(params.status));

  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/home/social-links?${query.toString()}`,
    null,
    null,
  );
  const { data } = parseReply<SocialLinkPage>(raw);
  if (!data || !Array.isArray(data.records) || !data.records.every(isValidSocialLink)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 查询社交链接详情及 X-Revision。 */
export async function readSocialLinkDetail(
  generation: string,
  socialId: string,
): Promise<{ social: SocialLinkItem; revision: string }> {
  if (!isValidId(socialId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/home/social-links/${socialId}`,
    null,
    null,
  );
  const { data, revision } = parseReply<SocialLinkItem>(raw);
  if (!isValidSocialLink(data) || !revision) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { social: data, revision };
}

/** 新建社交链接。 */
export async function createSocialLink(
  generation: string,
  payload: SocialLinkCreatePayload,
): Promise<SocialLinkItem> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/home/social-links',
    JSON.stringify({
      name: payload.name,
      icon: payload.icon,
      url: payload.url,
      sortOrder: payload.sortOrder,
      status: payload.status,
    }),
    null,
  );
  const { data, location } = parseReply<SocialLinkItem>(raw, 201);
  if (!isValidSocialLink(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  if (location && location !== `/api/v1/admin/home/social-links/${data.socialId}`) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 更新社交链接，携带 If-Revision。 */
export async function updateSocialLink(
  generation: string,
  socialId: string,
  revision: string,
  payload: SocialLinkUpdatePayload,
): Promise<{ social: SocialLinkItem; revision: string }> {
  if (!isValidId(socialId) || !revision) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    `/home/social-links/${socialId}`,
    JSON.stringify({
      name: payload.name,
      icon: payload.icon,
      url: payload.url,
      sortOrder: payload.sortOrder,
    }),
    revision,
  );
  const { data, revision: nextRevision } = parseReply<SocialLinkItem>(raw);
  if (!isValidSocialLink(data) || !nextRevision) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { social: data, revision: nextRevision };
}

/** 批量切换社交链接展示状态。 */
export async function batchUpdateSocialLinkStatus(
  generation: string,
  items: readonly SocialRevisionTarget[],
  status: SocialStatus,
): Promise<SocialRevisionTarget[]> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/home/social-links/batch-status',
    JSON.stringify({ items, status }),
    null,
  );
  const { data } = parseReply<{ items?: SocialRevisionTarget[] }>(raw);
  if (!data || !Array.isArray(data.items)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data.items;
}

/** 批量删除社交链接。 */
export async function batchDeleteSocialLinks(
  generation: string,
  items: readonly SocialRevisionTarget[],
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/home/social-links/batch-delete',
    JSON.stringify({ items }),
    null,
  );
  parseReply(raw);
}

/** 顺序读取所选社交链接的最新版本。 */
export async function prepareSocialLinkBatchItems(
  generation: string,
  ids: readonly string[],
  shouldCancel?: () => boolean,
): Promise<SocialRevisionTarget[]> {
  const unique = Array.from(new Set(ids));
  if (unique.length === 0 || unique.length > 100 || !unique.every(isValidId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const items: SocialRevisionTarget[] = [];
  for (const id of unique) {
    if (shouldCancel?.()) {
      throw new SessionError('ABORTED');
    }
    const { revision } = await readSocialLinkDetail(generation, id);
    items.push({ id, revision });
  }
  return items;
}

/** 读取社交链接完整排序列表与 X-Revision。 */
export async function readSocialLinkSortOrder(
  generation: string,
): Promise<{ items: ManualOrderItem[]; revision: string }> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    '/home/social-links/sort-order',
    null,
    null,
  );
  const { data, revision } = parseReply<ManualOrderItem[]>(raw);
  if (
    !revision ||
    !Array.isArray(data) ||
    !data.every((row) => row && typeof row.id === 'string' && typeof row.label === 'string')
  ) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { items: data, revision };
}

/** 保存社交链接完整顺序，携带 If-Revision。 */
export async function saveSocialLinkSortOrder(
  generation: string,
  ids: readonly string[],
  revision: string,
): Promise<void> {
  if (!revision || ids.length === 0 || !ids.every(isValidId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/home/social-links/sort-order',
    JSON.stringify({ ids }),
    revision,
  );
  parseReply(raw);
}
