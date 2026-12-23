/**
 * 导航与页面白名单模块 - 维护后台组件静态注册表、菜单树展开与页面准入过滤规则
 * 防止直接按后端字符串动态拼路径导入未知模块，确保只有已登记且权限/数据范围满足要求的页面才能注册路由
 */

/**
 * 本地受信任的后台页面组件白名单
 * 根据数据库菜单记录中的 component 键映射到图标、默认标题、所需查询权限、是否要求全量数据范围及异步组件加载器
 */
export const pageRegistry = {
  'content/article/index': {
    icon: 'document',
    title: '文章管理',
    permission: 'blog:article:query',
    load: () => import('@/views/Articles.vue'),
  },
  'content/category/index': {
    icon: 'folder',
    title: '分类管理',
    permission: 'blog:category:query',
    load: () => import('@/views/Categories.vue'),
  },
  'content/tag/index': {
    icon: 'tag',
    title: '标签管理',
    permission: 'blog:tag:query',
    load: () => import('@/views/Tags.vue'),
  },
  'content/comment/index': {
    icon: 'chat',
    title: '评论管理',
    permission: 'blog:comment:query',
    load: () => import('@/views/Comments.vue'),
  },
  'content/message/index': {
    icon: 'message',
    title: '留言管理',
    permission: 'blog:message:query',
    all: true,
    load: () => import('@/views/Messages.vue'),
  },
  'content/link/index': {
    icon: 'link',
    title: '友链管理',
    permission: 'blog:link:query',
    load: () => import('@/views/Links.vue'),
  },
  'content/file/index': {
    icon: 'picture',
    title: '文件管理',
    permission: 'blog:file:query',
    load: () => import('@/views/Files.vue'),
  },
  'content/music/index': {
    icon: 'music',
    title: '音乐管理',
    permission: 'blog:music:query',
    all: true,
    load: () => import('@/views/Music.vue'),
  },
  'content/rss/index': {
    icon: 'mail',
    title: '邮件订阅',
    permission: 'blog:rss:query',
    all: true,
    load: () => import('@/views/Subscriptions.vue'),
  },
  'system/user/index': {
    icon: 'user',
    title: '用户管理',
    permission: 'sys:user:query',
    load: () => import('@/views/Users.vue'),
  },
  'system/role/index': {
    icon: 'lock',
    title: '角色管理',
    permission: 'sys:role:query',
    load: () => import('@/views/Roles.vue'),
  },
  'system/permission/index': {
    icon: 'key',
    title: '权限管理',
    permission: 'sys:permission:query',
    load: () => import('@/views/Permissions.vue'),
  },
  'system/menu/index': {
    icon: 'menu',
    title: '菜单管理',
    permission: 'sys:menu:query',
    load: () => import('@/views/Menus.vue'),
  },
  'system/config/index': {
    icon: 'setting',
    title: '站点配置',
    permission: 'blog:config:query',
    load: () => import('@/views/Settings.vue'),
  },
  'system/log/index': {
    icon: 'log',
    title: '操作日志',
    permission: 'sys:log:query',
    all: true,
    load: () => import('@/views/Logs.vue'),
  },
  'home/profile/index': {
    icon: 'home',
    title: '站长资料',
    permission: 'site:ownerProfile:query',
    all: true,
    load: () => import('@/views/SiteOwnerProfile.vue'),
  },
  'home/social/index': {
    icon: 'share',
    title: '社交链接',
    permission: 'home:social:query',
    all: true,
    load: () => import('@/views/Socials.vue'),
  },
  'cv/experience/index': {
    icon: 'briefcase',
    title: '简历经历',
    permission: 'cv:experience:query',
    all: true,
    load: () => import('@/views/Experiences.vue'),
  },
  'cv/skill/index': {
    icon: 'medal',
    title: '简历技能',
    permission: 'cv:skill:query',
    all: true,
    load: () => import('@/views/Skills.vue'),
  },
  'statistics/overview/index': {
    icon: 'chart',
    title: '统计报表',
    permission: 'blog:statistics:query',
    all: true,
    load: () => import('@/views/Dashboard.vue'),
  },
  'statistics/visitor/index': {
    icon: 'visitor',
    title: '访客管理',
    permission: 'blog:visitor:query',
    all: true,
    load: () => import('@/views/Visitors.vue'),
  },
  'statistics/view/index': {
    icon: 'eye',
    title: '浏览记录',
    permission: 'blog:view:query',
    all: true,
    load: () => import('@/views/PageViews.vue'),
  },
}

/**
 * 深度优先展开菜单树为一维数组
 * 保持原始声明顺序，父节点始终排在自身子节点之前
 *
 * @param {Object[]} nodes 菜单树节点列表
 * @returns {Object[]} 按先序遍历展开后的菜单节点列表
 */
export function flattenMenus(nodes) {
  const result = []
  for (const node of nodes) {
    result.push(node)
    if (Array.isArray(node.children)) {
      result.push(...flattenMenus(node.children))
    }
  }
  return result
}

/**
 * 校验菜单路径是否为安全的站内路径
 * 仅允许以单个斜杠开头的字母、数字、斜杠、下划线与连字符路径，拒绝协议相对地址（//）及查询参数
 *
 * @param {string} path 待校验的菜单路径
 * @returns {boolean} 是否为合法的站内路由路径
 */
export function isInternalPath(path) {
  return typeof path === 'string' && /^\/(?!\/)[A-Za-z0-9/_-]*$/.test(path)
}

/**
 * 从菜单树中筛选出允许注册为页面路由的合法菜单节点
 * 已授权的隐藏页面仍可注册路由；按钮类型、禁用节点、未知组件名或数据范围不足的节点均被过滤
 *
 * @param {Object[]} menus 服务端返回的菜单树
 * @param {{ permissionCodes: string[], dataScopes: Record<string, string> }} capabilities 当前账号权限码与数据范围
 * @returns {Object[]} 通过白名单与权限范围校验的可访问页面列表
 */
export function allowedPages(menus, capabilities) {
  // 1. 先序展开整棵菜单树，保留所有层级的菜单节点（含隐藏页面）
  return flattenMenus(menus).filter((node) => {
    // 2. 校验组件名必须命中本地白名单自有属性，防止原型链属性绕过
    if (!Object.hasOwn(pageRegistry, node.component)) {
      return false
    }
    // 3. 仅放行启用状态的菜单项（M）、合法站内路径，且同时满足权限码与全量数据范围要求
    const page = pageRegistry[node.component]
    return (
      node.menuType === 'M' &&
      node.status === 1 &&
      isInternalPath(node.path) &&
      capabilities.permissionCodes.includes(page.permission) &&
      (!page.all || capabilities.dataScopes[page.permission] === 'ALL')
    )
  })
}
