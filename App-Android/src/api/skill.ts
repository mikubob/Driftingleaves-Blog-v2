/**
 * 简历技能接口
 * 管理技能资料与展示状态，手动调整后按编号列表保存顺序。
 */
import type { ManualOrderItem } from '@/components/manual-order-sheet';
import { apiBaseUrl, nativeSession, parseReply, SessionError } from '@/lib/api-client';

export type SkillStatus = 0 | 1;

export type SkillItem = {
  skillId: string;
  name: string;
  description: string | null;
  icon: string | null;
  sortOrder: number;
  status: SkillStatus;
  createTime?: string;
  updateTime?: string;
};

export type SkillPage = {
  page: number;
  pageSize: number;
  total: string;
  totalPages: string;
  records: SkillItem[];
};

export type SkillCreatePayload = {
  name: string;
  description: string | null;
  icon: string | null;
  sortOrder: number;
  status: SkillStatus;
};

export type SkillUpdatePayload = {
  name: string;
  description: string | null;
  icon: string | null;
  sortOrder: number;
};

const ID_PATTERN = /^[1-9]\d{0,18}$/;

function isValidId(value: unknown): value is string {
  return typeof value === 'string' && ID_PATTERN.test(value);
}

function isValidSkill(value: unknown): value is SkillItem {
  if (!value || typeof value !== 'object') return false;
  const row = value as Partial<SkillItem>;
  return (
    isValidId(row.skillId) &&
    typeof row.name === 'string' &&
    typeof row.sortOrder === 'number' &&
    (row.status === 0 || row.status === 1)
  );
}

/** 分页查询简历技能列表。 */
export async function readSkills(
  generation: string,
  params: { page: number; pageSize?: number; keyword?: string; status?: SkillStatus | null },
): Promise<SkillPage> {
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
    `/cv/skills?${query.toString()}`,
    null,
  );
  const { data } = parseReply<SkillPage>(raw);
  if (!data || !Array.isArray(data.records) || !data.records.every(isValidSkill)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 查询简历技能详情。 */
export async function readSkillDetail(
  generation: string,
  skillId: string,
): Promise<{ skill: SkillItem }> {
  if (!isValidId(skillId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', `/cv/skills/${skillId}`, null);
  const { data } = parseReply<SkillItem>(raw);
  if (!isValidSkill(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { skill: data };
}

/** 新建简历技能。 */
export async function createSkill(generation: string, payload: SkillCreatePayload): Promise<SkillItem> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/cv/skills',
    JSON.stringify({
      name: payload.name,
      description: payload.description,
      icon: payload.icon,
      sortOrder: payload.sortOrder,
      status: payload.status,
    }),
  );
  const { data, location } = parseReply<SkillItem>(raw, 201);
  if (!isValidSkill(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  if (location && location !== `/api/v1/admin/cv/skills/${data.skillId}`) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 更新简历技能。 */
export async function updateSkill(
  generation: string,
  skillId: string,
  payload: SkillUpdatePayload,
): Promise<{ skill: SkillItem }> {
  if (!isValidId(skillId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    `/cv/skills/${skillId}`,
    JSON.stringify({
      name: payload.name,
      description: payload.description,
      icon: payload.icon,
      sortOrder: payload.sortOrder,
    }),
  );
  const { data } = parseReply<SkillItem>(raw);
  if (!isValidSkill(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { skill: data };
}

/** 批量切换简历技能展示状态。 */
export async function batchUpdateSkillStatus(
  generation: string,
  ids: readonly string[],
  status: SkillStatus,
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/cv/skills/batch-status',
    JSON.stringify({ ids, status }),
  );
  parseReply(raw);
}

/** 批量删除简历技能。 */
export async function batchDeleteSkills(
  generation: string,
  ids: readonly string[],
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/cv/skills/batch-delete',
    JSON.stringify({ ids }),
  );
  parseReply(raw);
}

/** 读取简历技能完整排序列表。 */
export async function readSkillSortOrder(
  generation: string,
): Promise<{ items: ManualOrderItem[] }> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    '/cv/skills/sort-order',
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

/** 保存简历技能完整顺序。 */
export async function saveSkillSortOrder(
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
    '/cv/skills/sort-order',
    JSON.stringify({ ids }),
  );
  parseReply(raw);
}
