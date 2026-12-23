/**
 * 系统管理接口
 * 通过受限的后台请求入口处理账号授权、菜单维护和日志查询。
 */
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
  expected = 200,
) {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl, generation, method, path, body ? JSON.stringify(body) : null,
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

/** 读取单条系统管理记录详情。 */
export async function readSystemDetail(generation: string, resource: SystemResource, id: string) {
  const { data } = await systemRequest<SystemRecord>(generation, 'GET', `/${resource}/${id}`);
  if (!data) throw new SessionError('INVALID_RESPONSE');
  return { data };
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

/** 按目标 ID 批量删除或变更状态。 */
export async function submitSystemBatch(
  generation: string, resource: SystemResource, ids: readonly string[], action: 'delete' | 'enable' | 'disable',
) {
  const path = `/${resource}/batch-`;
  if (action === 'delete') {
    await systemRequest(generation, 'POST', path + action, { ids });
    return;
  }
  await submitSystemStatus(generation, resource, ids, action === 'enable');
}

/** 按资源类型提交启停或状态变更。 */
export async function submitSystemStatus(
  generation: string,
  resource: SystemResource,
  ids: readonly string[],
  enabled: boolean,
) {
  if (!ids.length || !ids.every(isResourceId)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  const path = '/' + resource + '/batch-';
  if (resource === 'users') {
    await systemRequest(generation, 'PUT', path + (enabled ? 'enable' : 'disable'), { ids });
    return;
  }
  await systemRequest(generation, 'PUT', path + 'status', { ids, status: enabled ? 1 : 0 });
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

/** 读取指定父节点下的同级菜单排序列表。 */
export async function readMenuOrder(generation: string, parentId: string | null) {
  const { data } = await systemRequest<ManualOrderItem[]>(generation, 'GET', menuOrderPath(parentId));
  if (!Array.isArray(data)) throw new SessionError('INVALID_RESPONSE');
  return { items: data };
}

/** 提交调整后的同级菜单 ID 顺序。 */
export async function saveMenuOrder(generation: string, parentId: string | null, ids: string[]) {
  await systemRequest(generation, 'PUT', menuOrderPath(parentId), { ids });
}
