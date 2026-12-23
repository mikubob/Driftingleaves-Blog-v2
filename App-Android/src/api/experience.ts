/**
 * 简历经历接口
 * 管理经历详情、展示状态和排序，批量操作使用选中记录的编号。
 */
import type { ManualOrderItem } from '@/components/manual-order-sheet';
import { apiBaseUrl, nativeSession, parseReply, SessionError } from '@/lib/api-client';

export type ExperienceStatus = 0 | 1;
export type ExperienceType = 0 | 1 | 2;

export type ExperienceItem = {
  experienceId: string;
  experienceType: ExperienceType;
  title: string;
  subtitle: string | null;
  logoUrl: string | null;
  content: string;
  startDate: string;
  endDate: string | null;
  sortOrder: number;
  status: ExperienceStatus;
  createTime?: string;
  updateTime?: string;
};

export type ExperiencePage = {
  page: number;
  pageSize: number;
  total: string;
  totalPages: string;
  records: ExperienceItem[];
};

export type ExperienceCreatePayload = {
  experienceType: ExperienceType;
  title: string;
  subtitle: string | null;
  logoUrl: string | null;
  content: string;
  startDate: string;
  endDate: string | null;
  sortOrder: number;
  status: ExperienceStatus;
};

export type ExperienceUpdatePayload = {
  experienceType: ExperienceType;
  title: string;
  subtitle: string | null;
  logoUrl: string | null;
  content: string;
  startDate: string;
  endDate: string | null;
  sortOrder: number;
};

const ID_PATTERN = /^[1-9]\d{0,18}$/;

function isValidId(value: unknown): value is string {
  return typeof value === 'string' && ID_PATTERN.test(value);
}

function isValidExperience(value: unknown): value is ExperienceItem {
  if (!value || typeof value !== 'object') return false;
  const row = value as Partial<ExperienceItem>;
  return (
    isValidId(row.experienceId) &&
    (row.experienceType === 0 || row.experienceType === 1 || row.experienceType === 2) &&
    typeof row.title === 'string' &&
    typeof row.content === 'string' &&
    typeof row.startDate === 'string' &&
    typeof row.sortOrder === 'number' &&
    (row.status === 0 || row.status === 1)
  );
}

/** 分页查询简历经历列表。 */
export async function readExperiences(
  generation: string,
  params: {
    page: number;
    pageSize?: number;
    keyword?: string;
    status?: ExperienceStatus | null;
    experienceType?: ExperienceType | null;
  },
): Promise<ExperiencePage> {
  const query = new URLSearchParams({
    page: String(params.page),
    pageSize: String(params.pageSize ?? 20),
  });
  if (params.keyword?.trim()) query.set('keyword', params.keyword.trim());
  if (params.status === 0 || params.status === 1) query.set('status', String(params.status));
  if (params.experienceType === 0 || params.experienceType === 1 || params.experienceType === 2) {
    query.set('experienceType', String(params.experienceType));
  }

  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/cv/experiences?${query.toString()}`,
    null,
  );
  const { data } = parseReply<ExperiencePage>(raw);
  if (!data || !Array.isArray(data.records) || !data.records.every(isValidExperience)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 查询简历经历详情。 */
export async function readExperienceDetail(
  generation: string,
  experienceId: string,
): Promise<{ experience: ExperienceItem }> {
  if (!isValidId(experienceId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    `/cv/experiences/${experienceId}`,
    null,
  );
  const { data } = parseReply<ExperienceItem>(raw);
  if (!isValidExperience(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { experience: data };
}

/** 新建简历经历。 */
export async function createExperience(
  generation: string,
  payload: ExperienceCreatePayload,
): Promise<ExperienceItem> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/cv/experiences',
    JSON.stringify({
      experienceType: payload.experienceType,
      title: payload.title,
      subtitle: payload.subtitle,
      logoUrl: payload.logoUrl,
      content: payload.content,
      startDate: payload.startDate,
      endDate: payload.endDate,
      sortOrder: payload.sortOrder,
      status: payload.status,
    }),
  );
  const { data, location } = parseReply<ExperienceItem>(raw, 201);
  if (!isValidExperience(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  if (location && location !== `/api/v1/admin/cv/experiences/${data.experienceId}`) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 更新简历经历。 */
export async function updateExperience(
  generation: string,
  experienceId: string,
  payload: ExperienceUpdatePayload,
): Promise<{ experience: ExperienceItem }> {
  if (!isValidId(experienceId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    `/cv/experiences/${experienceId}`,
    JSON.stringify({
      experienceType: payload.experienceType,
      title: payload.title,
      subtitle: payload.subtitle,
      logoUrl: payload.logoUrl,
      content: payload.content,
      startDate: payload.startDate,
      endDate: payload.endDate,
      sortOrder: payload.sortOrder,
    }),
  );
  const { data } = parseReply<ExperienceItem>(raw);
  if (!isValidExperience(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { experience: data };
}

/** 批量切换简历经历展示状态。 */
export async function batchUpdateExperienceStatus(
  generation: string,
  ids: readonly string[],
  status: ExperienceStatus,
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/cv/experiences/batch-status',
    JSON.stringify({ ids, status }),
  );
  parseReply(raw);
}

/** 批量删除简历经历。 */
export async function batchDeleteExperiences(
  generation: string,
  ids: readonly string[],
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/cv/experiences/batch-delete',
    JSON.stringify({ ids }),
  );
  parseReply(raw);
}

/** 读取简历经历完整排序列表。 */
export async function readExperienceSortOrder(
  generation: string,
): Promise<{ items: ManualOrderItem[] }> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    '/cv/experiences/sort-order',
    null,
  );
  const { data } = parseReply<ManualOrderItem[]>(raw);
  if (
    !Array.isArray(data) ||
    !data.every((row) => row && typeof row.id === 'string' && typeof row.label === 'string')
  ) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { items: data };
}

/** 保存简历经历完整顺序。 */
export async function saveExperienceSortOrder(
  generation: string,
  ids: readonly string[],
): Promise<void> {
  if (ids.length === 0 || !ids.every(isValidId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/cv/experiences/sort-order',
    JSON.stringify({ ids }),
  );
  parseReply(raw);
}
