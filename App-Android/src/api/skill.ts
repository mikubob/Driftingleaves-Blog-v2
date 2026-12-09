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

export type SkillRevisionTarget = { id: string; revision: string };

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
    null,
  );
  const { data } = parseReply<SkillPage>(raw);
  if (!data || !Array.isArray(data.records) || !data.records.every(isValidSkill)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 查询简历技能详情及 X-Revision。 */
export async function readSkillDetail(
  generation: string,
  skillId: string,
): Promise<{ skill: SkillItem; revision: string }> {
  if (!isValidId(skillId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', `/cv/skills/${skillId}`, null, null);
  const { data, revision } = parseReply<SkillItem>(raw);
  if (!isValidSkill(data) || !revision) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { skill: data, revision };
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
    null,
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

/** 更新简历技能，携带 If-Revision。 */
export async function updateSkill(
  generation: string,
  skillId: string,
  revision: string,
  payload: SkillUpdatePayload,
): Promise<{ skill: SkillItem; revision: string }> {
  if (!isValidId(skillId) || !revision) {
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
    revision,
  );
  const { data, revision: nextRevision } = parseReply<SkillItem>(raw);
  if (!isValidSkill(data) || !nextRevision) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { skill: data, revision: nextRevision };
}

/** 批量切换简历技能展示状态。 */
export async function batchUpdateSkillStatus(
  generation: string,
  items: readonly SkillRevisionTarget[],
  status: SkillStatus,
): Promise<SkillRevisionTarget[]> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/cv/skills/batch-status',
    JSON.stringify({ items, status }),
    null,
  );
  const { data } = parseReply<{ items?: SkillRevisionTarget[] }>(raw);
  if (!data || !Array.isArray(data.items)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data.items;
}

/** 批量删除简历技能。 */
export async function batchDeleteSkills(
  generation: string,
  items: readonly SkillRevisionTarget[],
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/cv/skills/batch-delete',
    JSON.stringify({ items }),
    null,
  );
  parseReply(raw);
}

/** 顺序读取所选简历技能的最新版本。 */
export async function prepareSkillBatchItems(
  generation: string,
  ids: readonly string[],
  shouldCancel?: () => boolean,
): Promise<SkillRevisionTarget[]> {
  const unique = Array.from(new Set(ids));
  if (unique.length === 0 || unique.length > 100 || !unique.every(isValidId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const items: SkillRevisionTarget[] = [];
  for (const id of unique) {
    if (shouldCancel?.()) {
      throw new SessionError('ABORTED');
    }
    const { revision } = await readSkillDetail(generation, id);
    items.push({ id, revision });
  }
  return items;
}

/** 读取简历技能完整排序列表与 X-Revision。 */
export async function readSkillSortOrder(
  generation: string,
): Promise<{ items: ManualOrderItem[]; revision: string }> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'GET',
    '/cv/skills/sort-order',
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

/** 保存简历技能完整顺序，携带 If-Revision。 */
export async function saveSkillSortOrder(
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
    '/cv/skills/sort-order',
    JSON.stringify({ ids }),
    revision,
  );
  parseReply(raw);
}
