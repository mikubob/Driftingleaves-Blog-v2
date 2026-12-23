/**
 * 分类管理接口
 * 按条件分页查询分类，手动排序时单独读取并提交完整顺序。
 */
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
  );
  const { data } = parseReply<CategoryPage>(raw);
  if (!data || !Array.isArray(data.records) || !data.records.every(isValidCategory)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 查询单个分类详情。 */
export async function readCategoryDetail(
  generation: string,
  categoryId: string,
): Promise<{ category: CategoryItem }> {
  if (!isValidId(categoryId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/categories/${categoryId}`,
    null,
  );
  const { data } = parseReply<CategoryItem>(raw);
  if (!isValidCategory(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { category: data };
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

/** 更新分类完整资料（不含展示状态）。 */
export async function updateCategory(
  generation: string,
  categoryId: string,
  payload: CategoryUpdatePayload,
): Promise<{ category: CategoryItem }> {
  if (!isValidId(categoryId)) {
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
  );
  const { data } = parseReply<CategoryItem>(raw);
  if (!isValidCategory(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { category: data };
}

/** 批量切换分类展示状态，单条同样走此接口。 */
export async function batchUpdateCategoryStatus(
  generation: string,
  ids: readonly string[],
  status: CategoryStatus,
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/categories/batch-status',
    JSON.stringify({ ids, status }),
  );
  parseReply(raw);
}

/** 批量删除分类，单条同样走此接口。 */
export async function batchDeleteCategories(
  generation: string,
  ids: readonly string[],
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/categories/batch-delete',
    JSON.stringify({ ids }),
  );
  parseReply(raw);
}

/** 读取分类完整排序列表。 */
export async function readCategorySortOrder(
  generation: string,
): Promise<{ items: ManualOrderItem[] }> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    '/categories/sort-order',
    null,
  );
  const { data } = parseReply<ManualOrderItem[]>(raw);
  if (
    !Array.isArray(data) ||
    !data.every((item) => isValidId(item?.id) && typeof item.label === 'string' && typeof item.sortOrder === 'number')
  ) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { items: data };
}

/** 提交调整后的完整分类 ID 顺序。 */
export async function saveCategorySortOrder(
  generation: string,
  ids: string[],
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/categories/sort-order',
    JSON.stringify({ ids }),
  );
  parseReply(raw);
}
