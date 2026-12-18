import type { Menu } from '@/api/auth';
import type { ManualOrderItem } from '@/components/manual-order-sheet';
import { apiBaseUrl, isResourceId, nativeSession, parseReply, SessionError } from '@/lib/api-client';

export type SystemResource = 'users' | 'roles' | 'permissions' | 'menus' | 'operation-logs';
export type SystemRecord = Record<string, unknown>;
export type OperationLogType = {
  code: string;
  label: string;
};
type SystemPage = { records: SystemRecord[]; totalPages: string };
export type MobileDevice = { sessionId: string; authenticatedAt: string; expiresAt: string };
export type OAuthBinding = { source: string; createTime: string };
export type SystemMenu = Menu & { menuId: string; permissionId: string | null; children?: SystemMenu[] };

/** 向后台系统管理白名单接口发起请求并校验返回包。 */
export async function systemRequest<T>(
  generation: string,
  method: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE',
  path: string,
  body?: object,
  revision?: string,
  expected = 200,
) {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl, generation, method, path, body ? JSON.stringify(body) : null, revision ?? null,
  );
  return parseReply<T>(raw, expected);
}

/** 分页查询用户、角色、权限或操作日志列表。 */
export async function readSystemPage(
  generation: string,
  resource: Exclude<SystemResource, 'menus'>,
  page: number,
  filters: Record<string, string>,
  pageSize = 20,
) {
  const query = new URLSearchParams({ page: String(page), pageSize: String(pageSize) });
  for (const [key, value] of Object.entries(filters)) {
    if (value.trim()) query.set(key, value.trim());
  }
  const { data } = await systemRequest<SystemPage>(generation, 'GET', `/${resource}?${query}`);
  if (!data || !Array.isArray(data.records)) throw new SessionError('INVALID_RESPONSE');
  return data;
}

/** 读取指定路径返回的系统管理数组列表（如菜单树、设备列表、第三方绑定）。 */
export async function readSystemList<T>(generation: string, path: string) {
  const { data } = await systemRequest<T[]>(generation, 'GET', path);
  if (!Array.isArray(data)) throw new SessionError('INVALID_RESPONSE');
  return data;
}

/** 查询操作日志类型字典。 */
export function readOperationLogTypes(generation: string) {
  return readSystemList<OperationLogType>(generation, '/operation-logs/types');
}

/** 读取单条系统管理记录详情及其 X-Revision（操作日志无版本号）。 */
export async function readSystemDetail(generation: string, resource: SystemResource, id: string) {
  const { data, revision } = await systemRequest<SystemRecord>(generation, 'GET', `/${resource}/${id}`);
  if (!data || (resource !== 'operation-logs' && !revision)) throw new SessionError('INVALID_RESPONSE');
  return { data, revision };
}

/**
 * 授权提交会整体替换原集合。缺失或格式错误时终止读取，只有明确的空数组才表示无授权。
 */
export function readGrantIds(value: unknown): string[] {
  if (!Array.isArray(value) || !value.every(isResourceId)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return value;
}

/** 批量操作前回读每条目标的版本，日志清理只提交 ID。 */
export async function submitSystemBatch(
  generation: string, resource: SystemResource, ids: readonly string[], action: 'delete' | 'enable' | 'disable',
) {
  const path = `/${resource}/batch-`;
  // 1. 操作日志无并发版本，直接批量删除。
  if (resource === 'operation-logs') {
    await systemRequest(generation, 'POST', path + 'delete', { ids });
    return;
  }

  // 2. 逐条读取最新 X-Revision 后按资源类型提交批量删除或启停请求。
  const items = [];
  for (const id of ids) {
    const { revision } = await readSystemDetail(generation, resource, id);
    items.push({ id, revision });
  }
  if (action === 'delete') {
    await systemRequest(generation, 'POST', path + action, { items });
    return;
  }
  await submitSystemStatus(generation, resource, items, action === 'enable');
}

/** 按调用方已确认的版本更新状态，避免连续写入之间覆盖他人的修改。 */
export async function submitSystemStatus(
  generation: string,
  resource: SystemResource,
  items: readonly { id: string; revision?: string }[],
  enabled: boolean,
) {
  if (!items.length || items.some((item) => !isResourceId(item.id) || !item.revision)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  const path = '/' + resource + '/batch-';
  if (resource === 'users') {
    await systemRequest(generation, 'PUT', path + (enabled ? 'enable' : 'disable'), { items });
    return;
  }
  await systemRequest(generation, 'PUT', path + 'status', { items, status: enabled ? 1 : 0 });
}

/** 分页读取系统选项，供筛选、关联和授权使用。 */
export async function readSystemDictionary(generation: string, resource: 'roles' | 'permissions' | 'users') {
  const first = await readSystemPage(generation, resource, 1, {}, 100);
  const totalPages = BigInt(first.totalPages);
  if (totalPages > 100000n) {
    throw new SessionError('PAGE_LIMIT_EXCEEDED');
  }
  const records = [...first.records];
  for (let page = 2; BigInt(page) <= totalPages; page += 1) {
    const result = await readSystemPage(generation, resource, page, {}, 100);
    records.push(...result.records);
  }
  return records;
}

/** 构造同级菜单排序接口路径。 */
function menuOrderPath(parentId: string | null) {
  return parentId ? `/menus/sort-order?parentId=${parentId}` : '/menus/sort-order';
}

/** 读取指定父节点下的同级菜单排序列表与 X-Revision。 */
export async function readMenuOrder(generation: string, parentId: string | null) {
  const { data, revision } = await systemRequest<ManualOrderItem[]>(generation, 'GET', menuOrderPath(parentId));
  if (!Array.isArray(data) || !revision) throw new SessionError('INVALID_RESPONSE');
  return { items: data, revision };
}

/** 提交调整后的同级菜单 ID 顺序与 If-Revision。 */
export async function saveMenuOrder(generation: string, parentId: string | null, ids: string[], revision: string) {
  await systemRequest(generation, 'PUT', menuOrderPath(parentId), { ids }, revision);
}
