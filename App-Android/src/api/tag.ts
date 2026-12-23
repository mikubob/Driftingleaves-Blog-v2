/**
 * 标签管理接口
 * 按关键词查询标签，新增和编辑分别提交，删除统一使用编号列表。
 */
import { apiBaseUrl, nativeSession, parseReply, SessionError } from '@/lib/api-client';

export type TagItem = {
  tagId: string;
  tagName: string;
  slug: string;
  createTime?: string;
  updateTime?: string;
};

export type TagPage = {
  page: number;
  pageSize: number;
  total: string;
  totalPages: string;
  records: TagItem[];
};

export type TagWritePayload = {
  tagName: string;
  slug: string;
};

const ID_PATTERN = /^[1-9]\d{0,18}$/;

function isValidId(value: unknown): value is string {
  return typeof value === 'string' && ID_PATTERN.test(value);
}

function isValidTag(value: unknown): value is TagItem {
  if (!value || typeof value !== 'object') return false;
  const row = value as Partial<TagItem>;
  return isValidId(row.tagId) && typeof row.tagName === 'string' && typeof row.slug === 'string';
}

/** 分页查询标签列表，支持关键词筛选。 */
export async function readTags(
  generation: string,
  params: { page: number; pageSize?: number; keyword?: string },
): Promise<TagPage> {
  const query = new URLSearchParams({
    page: String(params.page),
    pageSize: String(params.pageSize ?? 20),
  });
  const trimmed = params.keyword?.trim();
  if (trimmed) {
    query.set('keyword', trimmed);
  }
  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', `/tags?${query.toString()}`, null);
  const { data } = parseReply<TagPage>(raw);
  if (!data || !Array.isArray(data.records) || !data.records.every(isValidTag)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 查询单个标签详情。 */
export async function readTagDetail(
  generation: string,
  tagId: string,
): Promise<{ tag: TagItem }> {
  if (!isValidId(tagId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', `/tags/${tagId}`, null);
  const { data } = parseReply<TagItem>(raw);
  if (!isValidTag(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { tag: data };
}

/** 创建标签，校验 201 与 Location 响应头。 */
export async function createTag(generation: string, payload: TagWritePayload): Promise<TagItem> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/tags',
    JSON.stringify(payload),
  );
  const { data, location } = parseReply<TagItem>(raw, 201);
  if (!isValidTag(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  if (location && location !== `/api/v1/admin/tags/${data.tagId}`) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 修改标签。 */
export async function updateTag(
  generation: string,
  tagId: string,
  payload: TagWritePayload,
): Promise<{ tag: TagItem }> {
  if (!isValidId(tagId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    `/tags/${tagId}`,
    JSON.stringify(payload),
  );
  const { data } = parseReply<TagItem>(raw);
  if (!isValidTag(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { tag: data };
}

/** 批量删除标签，单条同样复用此接口。 */
export async function batchDeleteTags(generation: string, ids: readonly string[]): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/tags/batch-delete',
    JSON.stringify({ ids }),
  );
  parseReply(raw);
}
