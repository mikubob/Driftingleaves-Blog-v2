/**
 * 后台菜单与路由匹配
 * 只解析本地登记的页面，分别判断页面访问权限和菜单可见性。
 */
import type { Capabilities, Menu } from '@/api/auth';

export type ManagementGroupKey = 'content' | 'site' | 'statistics' | 'system';

export type PageComponentKey =
  | 'content/article/index'
  | 'content/category/index'
  | 'content/tag/index'
  | 'content/comment/index'
  | 'content/message/index'
  | 'content/link/index'
  | 'content/file/index'
  | 'content/music/index'
  | 'content/rss/index'
  | 'system/user/index'
  | 'system/role/index'
  | 'system/permission/index'
  | 'system/menu/index'
  | 'system/config/index'
  | 'system/log/index'
  | 'home/profile/index'
  | 'home/social/index'
  | 'cv/experience/index'
  | 'cv/skill/index'
  | 'statistics/overview/index'
  | 'statistics/visitor/index'
  | 'statistics/view/index';

export type PageEntry = {
  title: string;
  permission: string;
  all?: true;
  group: ManagementGroupKey;
  icon: { ios: string; android: string };
  implemented: boolean;
};

export type ResolvedPage = {
  component: PageComponentKey;
  entry: PageEntry;
  node: Menu;
  title: string;
};

export type ManagementGroup = {
  key: ManagementGroupKey;
  title: string;
  items: ResolvedPage[];
};

/** 全部管理分组顺序，空组在渲染前自动隐藏。 */
export const managementGroups: readonly { key: ManagementGroupKey; title: string }[] = [
  { key: 'content', title: '内容管理' },
  { key: 'site', title: '站点与简历' },
  { key: 'statistics', title: '访问统计' },
  { key: 'system', title: '系统管理' },
];

/** 与网页端 navigation.js 一致的 22 个本地组件登记表，拒绝未登记组件和按钮节点。 */
export const pageRegistry: Record<PageComponentKey, PageEntry> = {
  'content/article/index': {
    title: '文章管理',
    permission: 'blog:article:query',
    group: 'content',
    icon: { ios: 'doc.text', android: 'article' },
    implemented: true,
  },
  'content/category/index': {
    title: '分类管理',
    permission: 'blog:category:query',
    group: 'content',
    icon: { ios: 'folder', android: 'folder' },
    implemented: true,
  },
  'content/tag/index': {
    title: '标签管理',
    permission: 'blog:tag:query',
    group: 'content',
    icon: { ios: 'tag', android: 'label' },
    implemented: true,
  },
  'content/comment/index': {
    title: '评论管理',
    permission: 'blog:comment:query',
    group: 'content',
    icon: { ios: 'bubble.left', android: 'chat_bubble' },
    implemented: true,
  },
  'content/message/index': {
    title: '留言管理',
    permission: 'blog:message:query',
    all: true,
    group: 'content',
    icon: { ios: 'envelope', android: 'mail' },
    implemented: true,
  },
  'content/link/index': {
    title: '友链管理',
    permission: 'blog:link:query',
    group: 'content',
    icon: { ios: 'link', android: 'link' },
    implemented: true,
  },
  'content/file/index': {
    title: '文件管理',
    permission: 'blog:file:query',
    group: 'content',
    icon: { ios: 'photo', android: 'image' },
    implemented: true,
  },
  'content/music/index': {
    title: '音乐管理',
    permission: 'blog:music:query',
    all: true,
    group: 'content',
    icon: { ios: 'music.note', android: 'music_note' },
    implemented: true,
  },
  'content/rss/index': {
    title: '邮件订阅',
    permission: 'blog:rss:query',
    all: true,
    group: 'content',
    icon: { ios: 'tray.full', android: 'mark_email_read' },
    implemented: true,
  },
  'system/user/index': {
    title: '用户管理',
    permission: 'sys:user:query',
    group: 'system',
    icon: { ios: 'person.2', android: 'group' },
    implemented: true,
  },
  'system/role/index': {
    title: '角色管理',
    permission: 'sys:role:query',
    group: 'system',
    icon: { ios: 'lock', android: 'admin_panel_settings' },
    implemented: true,
  },
  'system/permission/index': {
    title: '权限管理',
    permission: 'sys:permission:query',
    group: 'system',
    icon: { ios: 'key', android: 'vpn_key' },
    implemented: true,
  },
  'system/menu/index': {
    title: '菜单管理',
    permission: 'sys:menu:query',
    group: 'system',
    icon: { ios: 'list.bullet', android: 'menu' },
    implemented: true,
  },
  'system/config/index': {
    title: '站点配置',
    permission: 'blog:config:query',
    group: 'site',
    icon: { ios: 'gearshape', android: 'settings' },
    implemented: true,
  },
  'system/log/index': {
    title: '操作日志',
    permission: 'sys:log:query',
    all: true,
    group: 'system',
    icon: { ios: 'doc.plaintext', android: 'receipt_long' },
    implemented: true,
  },
  'home/profile/index': {
    title: '站长资料',
    permission: 'site:ownerProfile:query',
    all: true,
    group: 'site',
    icon: { ios: 'house', android: 'home' },
    implemented: true,
  },
  'home/social/index': {
    title: '社交链接',
    permission: 'home:social:query',
    all: true,
    group: 'site',
    icon: { ios: 'square.and.arrow.up', android: 'share' },
    implemented: true,
  },
  'cv/experience/index': {
    title: '简历经历',
    permission: 'cv:experience:query',
    all: true,
    group: 'site',
    icon: { ios: 'briefcase', android: 'work' },
    implemented: true,
  },
  'cv/skill/index': {
    title: '简历技能',
    permission: 'cv:skill:query',
    all: true,
    group: 'site',
    icon: { ios: 'rosette', android: 'workspace_premium' },
    implemented: true,
  },
  'statistics/overview/index': {
    title: '统计报表',
    permission: 'blog:statistics:query',
    all: true,
    group: 'statistics',
    icon: { ios: 'chart.bar', android: 'bar_chart' },
    implemented: true,
  },
  'statistics/visitor/index': {
    title: '访客管理',
    permission: 'blog:visitor:query',
    all: true,
    group: 'statistics',
    icon: { ios: 'person.crop.circle', android: 'badge' },
    implemented: true,
  },
  'statistics/view/index': {
    title: '浏览记录',
    permission: 'blog:view:query',
    all: true,
    group: 'statistics',
    icon: { ios: 'eye', android: 'visibility' },
    implemented: true,
  },
};

/** 判断组件名是否在本地 22 个白名单页面中。 */
export function isRegisteredComponent(component: unknown): component is PageComponentKey {
  return typeof component === 'string' && Object.prototype.hasOwnProperty.call(pageRegistry, component);
}

/** 检查菜单路径是否指向站内，拒绝协议相对地址和带参数的路径。 */
export function isInternalPath(path: unknown): path is string {
  return typeof path === 'string' && /^\/(?!\/)[A-Za-z0-9/_-]*$/.test(path);
}

/** 按原顺序展开菜单树，每个父节点排在子节点前。 */
export function flattenMenus(nodes: readonly Menu[]): Menu[] {
  const result: Menu[] = [];
  for (const node of nodes) {
    result.push(node);
    if (Array.isArray(node.children)) {
      result.push(...flattenMenus(node.children));
    }
  }
  return result;
}

/** 校验单个菜单节点是否可访问（不要求菜单可见，隐藏页允许深链打开）。 */
function resolveNodeIfAllowed(node: Menu, capabilities: Capabilities): ResolvedPage | null {
  if (node.menuType !== 'M' || node.status !== 1) {
    return null;
  }
  if (!isRegisteredComponent(node.component) || !isInternalPath(node.path)) {
    return null;
  }
  const entry = pageRegistry[node.component];
  if (!capabilities.permissionCodes.includes(entry.permission)) {
    return null;
  }
  if (entry.all && capabilities.dataScopes[entry.permission] !== 'ALL') {
    return null;
  }
  return {
    component: node.component,
    entry,
    node,
    title: node.menuName?.trim() || entry.title,
  };
}

/** 返回当前账号全部可访问页面，包含已授权的隐藏页面；按钮与未知组件不会进入结果。 */
export function allowedPages(menus: readonly Menu[], capabilities: Capabilities): ResolvedPage[] {
  const result: ResolvedPage[] = [];
  const seen = new Set<PageComponentKey>();
  for (const node of flattenMenus(menus)) {
    const resolved = resolveNodeIfAllowed(node, capabilities);
    if (resolved && !seen.has(resolved.component)) {
      seen.add(resolved.component);
      result.push(resolved);
    }
  }
  return result;
}

/** 返回应在导航和工作台展示的可见页面，要求节点及祖先目录均启用且可见。 */
export function visibleMenuPages(menus: readonly Menu[], capabilities: Capabilities): ResolvedPage[] {
  const result: ResolvedPage[] = [];
  const seen = new Set<PageComponentKey>();

  function collect(nodes: readonly Menu[]) {
    for (const node of nodes) {
      if (node.status !== 1 || node.isVisible !== 1) {
        continue;
      }
      if (node.menuType === 'D') {
        if (Array.isArray(node.children)) {
          collect(node.children);
        }
        continue;
      }
      const resolved = resolveNodeIfAllowed(node, capabilities);
      if (resolved && !seen.has(resolved.component)) {
        seen.add(resolved.component);
        result.push(resolved);
      }
    }
  }

  collect(menus);
  return result;
}

/** 按工作台分组汇总可见管理入口，自动隐藏没有可见页面的空组。 */
export function visibleMenuGroups(menus: readonly Menu[], capabilities: Capabilities): ManagementGroup[] {
  const visible = visibleMenuPages(menus, capabilities);
  const groups: ManagementGroup[] = [];
  for (const group of managementGroups) {
    const items = visible.filter((item) => item.entry.group === group.key);
    if (items.length > 0) {
      groups.push({ key: group.key, title: group.title, items });
    }
  }
  return groups;
}

/** 按组件名或站内路径解析当前账号可访问的页面（支持已授权隐藏页深链，拒绝按钮与未知组件）。 */
export function resolveAccessiblePage(
  menus: readonly Menu[],
  capabilities: Capabilities,
  query: { component?: string; path?: string },
): ResolvedPage | null {
  const pages = allowedPages(menus, capabilities);
  if (query.component) {
    if (!isRegisteredComponent(query.component)) {
      return null;
    }
    return pages.find((page) => page.component === query.component) ?? null;
  }
  if (query.path) {
    if (!isInternalPath(query.path)) {
      return null;
    }
    return pages.find((page) => page.node.path === query.path) ?? null;
  }
  return null;
}

/** 判断页面是否允许访问（含隐藏页深链）。 */
export function canAccessComponent(
  menus: readonly Menu[],
  capabilities: Capabilities,
  component: PageComponentKey,
): boolean {
  return allowedPages(menus, capabilities).some((page) => page.component === component);
}

/** 判断页面是否在菜单导航中可见。 */
export function isComponentVisible(
  menus: readonly Menu[],
  capabilities: Capabilities,
  component: PageComponentKey,
): boolean {
  return visibleMenuPages(menus, capabilities).some((page) => page.component === component);
}
