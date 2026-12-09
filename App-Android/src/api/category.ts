import type { ManualOrderItem } from '@/components/manual-order-sheet';
import { apiBaseUrl, nativeSession, parseReply, SessionError } from '@/lib/api-client';

export type CategoryStatus = 0 | 1;

export type CategoryItem = {
  categoryId: string;
  categoryName: string;
  slug: string;
  description: string | null;
  sortOrder: number;
  status: CategoryStatus;
  createTime?: string;
  updateTime?: string;
};

export type CategoryPage = {
  page: number;
  pageSize: number;
  total: string;
  totalPages: string;
  records: CategoryItem[];
};

export type CategoryCreatePayload = {
  categoryName: string;
  slug: string;
  description: string | null;
  sortOrder: number;
  status: CategoryStatus;
};

export type CategoryUpdatePayload = {
  categoryName: string;
  slug: string;
  description: string | null;
  sortOrder: number;
};

export type RevisionTarget = {
  id: string;
  revision: string;
};

const ID_PATTERN = /^[1-9]\d{0,18}$/;

function isValidId(value: unknown): value is string {
  return typeof value === 'string' && ID_PATTERN.test(value);
}

function isValidCategory(value: unknown): value is CategoryItem {
  if (!value || typeof value !== 'object') return false;
  const row = value as Partial<CategoryItem>;
  return (
    isValidId(row.categoryId) &&
    typeof row.categoryName === 'string' &&
    typeof row.slug === 'string' &&
    (row.description === null || row.description === undefined || typeof row.description === 'string') &&
    typeof row.sortOrder === 'number' &&
    (row.status === 0 || row.status === 1)
  );
}

/** 分页查询分类列表，沿用后台 keyword 与 status 筛选参数。 */
export async function readCategories(
  generation: string,
  params: { page: number; pageSize?: number; keyword?: string; status?: CategoryStatus | null },
): Promise<CategoryPage> {
  const pageSize = params.pageSize ?? 20;
  const query = new URLSearchParams({
    page: String(params.page),
    pageSize: String(pageSize),
  });
  const trimmed = params.keyword?.trim();
  if (trimmed) {
    query.set('keyword', trimmed);
  }
  if (params.status === 0 || params.status === 1) {
    query.set('status', String(params.status));
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/categories?${query.toString()}`,
    null,
    null,
  );
  const { data } = parseReply<CategoryPage>(raw);
  if (!data || !Array.isArray(data.records) || !data.records.every(isValidCategory)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 查询单个分类详情及带引号的 X-Revision。 */
export async function readCategoryDetail(
  generation: string,
  categoryId: string,
): Promise<{ category: CategoryItem; revision: string }> {
  if (!isValidId(categoryId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/categories/${categoryId}`,
    null,
    null,
  );
  const { data, revision } = parseReply<CategoryItem>(raw);
  if (!isValidCategory(data) || !revision) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { category: data, revision };
}

/** 创建分类并校验 201 与 Location 响应头。 */
export async function createCategory(
  generation: string,
  payload: CategoryCreatePayload,
): Promise<CategoryItem> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/categories',
    JSON.stringify(payload),
    null,
  );
  const { data, location } = parseReply<CategoryItem>(raw, 201);
  if (!isValidCategory(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  if (location && location !== `/api/v1/admin/categories/${data.categoryId}`) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 更新分类完整资料（不含展示状态），携带 If-Revision。 */
export async function updateCategory(
  generation: string,
  categoryId: string,
  revision: string,
  payload: CategoryUpdatePayload,
): Promise<{ category: CategoryItem; revision: string }> {
  if (!isValidId(categoryId) || !revision) {
    throw new SessionError('VALIDATION_ERROR');
  }
  // 显式保留 description 字段（允许为 null），满足后台完整替换校验。
  const body = JSON.stringify({
    categoryName: payload.categoryName,
    slug: payload.slug,
    description: payload.description,
    sortOrder: payload.sortOrder,
  });
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    `/categories/${categoryId}`,
    body,
    revision,
  );
  const { data, revision: nextRevision } = parseReply<CategoryItem>(raw);
  if (!isValidCategory(data) || !nextRevision) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { category: data, revision: nextRevision };
}

/** 批量切换分类展示状态，单条同样走此接口。 */
export async function batchUpdateCategoryStatus(
  generation: string,
  items: readonly RevisionTarget[],
  status: CategoryStatus,
): Promise<RevisionTarget[]> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/categories/batch-status',
    JSON.stringify({ items, status }),
    null,
  );
  const { data } = parseReply<{ items?: RevisionTarget[] }>(raw);
  if (!data || !Array.isArray(data.items)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data.items;
}

/** 批量删除分类，单条同样走此接口。 */
export async function batchDeleteCategories(
  generation: string,
  items: readonly RevisionTarget[],
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/categories/batch-delete',
    JSON.stringify({ items }),
    null,
  );
  parseReply(raw);
}

/** 顺序读取所选分类的最新版本，任一条失败立即中止整批操作。 */
export async function prepareCategoryBatchItems(
  generation: string,
  ids: readonly string[],
  shouldCancel?: () => boolean,
): Promise<RevisionTarget[]> {
  const unique = Array.from(new Set(ids));
  if (unique.length === 0 || unique.length > 100 || !unique.every(isValidId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const items: RevisionTarget[] = [];
  for (const id of unique) {
    if (shouldCancel?.()) {
      throw new SessionError('ABORTED');
    }
    const { revision } = await readCategoryDetail(generation, id);
    items.push({ id, revision });
  }
  return items;
}

/** 读取分类完整排序列表与 X-Revision。 */
export async function readCategorySortOrder(
  generation: string,
): Promise<{ items: ManualOrderItem[]; revision: string }> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    '/categories/sort-order',
    null,
    null,
  );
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

/** 提交调整后的完整分类 ID 顺序与 If-Revision。 */
export async function saveCategorySortOrder(
  generation: string,
  ids: string[],
  revision: string,
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/categories/sort-order',
    JSON.stringify({ ids }),
    revision,
  );
  parseReply(raw);
}
