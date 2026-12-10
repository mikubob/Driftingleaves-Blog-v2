
import type { SystemRecord, SystemResource } from '@/api/system';
import { SessionError } from '@/lib/api-client';
import { recordText, statusOptions, validatePasswordInput, type Field, type Values } from './system-controls';

export const logOperationLabels: Record<string, string> = {
  create: '新增',
  update: '更新',
  delete: '删除',
  status: '更新状态',
  review: '审核',
  restore: '恢复',
  purge: '永久删除',
  block: '封禁',
  unblock: '解封',
  grant: '授权',
  reply: '回复',
  upload: '上传',
  'sort-order': '调整排序',
  'revoke-sessions': '撤销会话',
};

export const logOperationOptions = [
  ...Object.entries(logOperationLabels).map(([value, label]) => ({ value, label })),
  ...['status', 'review', 'restore', 'delete', 'purge', 'block', 'unblock'].map((operation) => ({
    value: 'batch-' + operation,
    label: '批量' + logOperationLabels[operation],
  })),
];

export const logTargetOptions = Object.entries({
  'blog:article': '文章',
  'blog:category': '分类',
  'blog:tag': '标签',
  'blog:comment': '评论',
  'blog:message': '留言',
  'blog:link': '友链',
  'blog:music': '音乐',
  'blog:rss': '订阅',
  'blog:file': '文件',
  'blog:config': '站点配置',
  'blog:view': '浏览记录',
  'blog:visitor': '访客',
  'cv:experience': '简历经历',
  'cv:skill': '简历技能',
  'home:profile': '主页资料',
  'home:social': '社交链接',
  'sys:user': '用户',
  'sys:role': '角色',
  'sys:permission': '权限',
  'sys:menu': '菜单',
  'sys:log': '操作日志',
}).map(([value, label]) => ({ value, label }));

/** 将操作日志的操作类型转为中文展示名，兼容 batch- 前缀与 selectedCount 判重。 */
export function formatLogOperationType(rawType: string, record?: SystemRecord) {
  const operation = rawType.replace(/^batch-/, '');
  const mapped = logOperationLabels[operation];
  if (!mapped) return rawType;
  const nestedCount =
    record?.operationData && typeof record.operationData === 'object' && !Array.isArray(record.operationData)
      ? recordText((record.operationData as SystemRecord).selectedCount)
      : '';
  const selectedCount = recordText(record?.selectedCount) || nestedCount;
  const prefix = operation !== rawType && selectedCount !== '1' ? '批量' : '';
  return prefix + mapped;
}

const status: Field = { key: 'status', label: '状态', options: statusOptions };
const integer = { key: 'sortOrder', label: '排序值' };
const nullable = ['email', 'avatar', 'intro', 'description', 'parentId', 'routeName', 'path', 'component', 'icon', 'permissionId'];
const roleScope: Field = {
  key: 'dataScope', label: '数据范围', options: [
    { label: '本人（SELF）', value: 'SELF' }, { label: '全部（ALL）', value: 'ALL' },
  ],
};
const keyword: Field = { key: 'keyword', label: '关键词' };
const statusFilter: Field = { ...status, options: [{ label: '全部', value: '' }, ...statusOptions] };

export const profileFields: Field[] = [
  { key: 'nickname', label: '昵称' },
  { key: 'email', label: '邮箱' },
  { key: 'avatar', label: '头像链接' },
  { key: 'intro', label: '简介', multiline: true },
];

type ResourceSpec = {
  title: string;
  permission: string;
  id: string;
  name: string;
  caption: string;
  fields: readonly Field[];
  createFields: readonly Field[];
  filters: readonly Field[];
};

export const resources: Record<SystemResource, ResourceSpec> = {
  users: {
    title: '用户管理', permission: 'sys:user', id: 'userId', name: 'nickname', caption: 'username',
    fields: profileFields,
    createFields: [{ key: 'username', label: '用户名' }, { key: 'password', label: '初始密码', secure: true }],
    filters: [keyword, statusFilter],
  },
  roles: {
    title: '角色管理', permission: 'sys:role', id: 'roleId', name: 'roleName', caption: 'roleCode',
    fields: [{ key: 'roleName', label: '角色名称' }, { key: 'description', label: '说明', multiline: true }, roleScope],
    createFields: [{ key: 'roleCode', label: '角色编码' }],
    filters: [keyword, statusFilter],
  },
  permissions: {
    title: '权限字典', permission: 'sys:permission', id: 'permissionId', name: 'permissionName', caption: 'permissionCode',
    fields: [{ key: 'permissionName', label: '权限名称' }, { key: 'module', label: '模块' },
      { key: 'description', label: '说明', multiline: true }],
    createFields: [{ key: 'permissionCode', label: '权限编码' }],
    filters: [keyword, { key: 'module', label: '模块' }, statusFilter],
  },
  menus: {
    title: '菜单管理', permission: 'sys:menu', id: 'menuId', name: 'menuName', caption: 'menuCode',
    createFields: [{ key: 'menuCode', label: '菜单编码' }],
    fields: [
      { key: 'menuName', label: '菜单名称' },
      { key: 'parentId', label: '父节点 ID（根节点留空）' },
      { key: 'menuType', label: '类型', options: [
        { label: '目录', value: 'D' }, { label: '页面', value: 'M' }, { label: '按钮', value: 'B' },
      ] },
      { key: 'routeName', label: '路由名称' },
      { key: 'path', label: '站内路径' },
      { key: 'component', label: '组件' },
      { key: 'icon', label: '图标' },
      { key: 'permissionId', label: '权限 ID' },
      integer,
      { key: 'isVisible', label: '可见性', options: [{ label: '显示', value: '1' }, { label: '隐藏', value: '0' }] },
      { key: 'keepAlive', label: '缓存页面', options: [{ label: '开启', value: '1' }, { label: '关闭', value: '0' }] },
    ],
    filters: [],
  },
  'operation-logs': {
    title: '操作日志', permission: 'sys:log', id: 'logId', name: 'operationType', caption: 'operationTarget',
    fields: [], createFields: [],
    filters: [
      { key: 'userId', label: '操作人 ID' }, { key: 'targetId', label: '目标 ID' },
      { key: 'result', label: '执行结果', options: [
        { label: '全部', value: '' }, { label: '成功', value: '1' }, { label: '失败', value: '0' },
      ] },
    ],
  },
};

/** 根据资源类型、是否新建及菜单类型，返回当前表单应展示的字段列表。 */
export function editFields(resource: SystemResource, creating: boolean, menuType: string) {
  const spec = resources[resource];
  let fields = spec.fields;
  if (resource === 'menus') {
    fields = fields.filter(({ key }) => {
      if (['routeName', 'path', 'icon'].includes(key)) return menuType !== 'B';
      if (key === 'permissionId') return menuType !== 'D';
      if (key === 'component') return menuType !== 'B';
      if (key === 'keepAlive') return menuType === 'M';
      if (key === 'isVisible') return menuType !== 'B';
      return true;
    });
  }
  return creating ? [...spec.createFields, ...fields, status] : [...fields, status];
}

/** 将表单字符串映射转换为接口提交载荷，保留密码原值并补齐菜单完整替换所需字段。 */
export function editPayload(resource: SystemResource, creating: boolean, values: Values, original: SystemRecord) {
  // 1. 按当前生效字段转换数值、可空项与字符串（密码不做 trim）。
  const fields = editFields(resource, creating, values.menuType);
  const body: SystemRecord = {};
  for (const { key } of fields) {
    if (!creating && key === 'status') continue;
    const value = key === 'password' ? (values[key] ?? '') : (values[key] ?? '').trim();
    if (key === 'password' && creating) {
      const passwordError = validatePasswordInput(value);
      if (passwordError) {
        throw new SessionError('VALIDATION_ERROR', undefined, 400, passwordError);
      }
    }
    if (['status', 'sortOrder', 'isVisible', 'keepAlive'].includes(key)) {
      const parsed = Number(value === '' && key === 'sortOrder' ? '0' : value);
      if (!Number.isInteger(parsed) || (key === 'sortOrder' && (parsed < -2147483648 || parsed > 2147483647))) {
        throw new SessionError('VALIDATION_ERROR', undefined, 400, key === 'sortOrder' ? '排序值须为 32 位整数' : '参数格式不正确');
      }
      body[key] = parsed;
    } else {
      body[key] = nullable.includes(key) ? value || null : value;
    }
  }

  // 2. 菜单 PUT/POST 补齐切换类型后未展示的字段默认值。
  if (resource === 'menus') {
    // 完整替换要求补齐新类型不使用的字段。
    for (const key of ['routeName', 'path', 'component', 'icon', 'permissionId']) {
      body[key] ??= null;
    }
    if (values.menuType === 'D') body.component ??= 'Layout';
    if (values.menuType === 'B') body.isVisible = 0;
    body.keepAlive ??= 0;
  }

  // 3. 修改用户邮箱时附带邮箱验证码（按小写比较，避免仅大小写变化误判）。
  const nextEmail = typeof body.email === 'string' ? body.email.toLowerCase() : '';
  const prevEmail = recordText(original.email).toLowerCase();
  if (resource === 'users' && !creating && nextEmail !== prevEmail) {
    body.emailCode = values.emailCode?.trim() || undefined;
  }
  return body;
}

export const initialValues = { status: '1', dataScope: 'SELF', menuType: 'D', sortOrder: '0', isVisible: '1', keepAlive: '0' };
