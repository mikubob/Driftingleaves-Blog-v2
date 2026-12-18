/** 根据数据库中的组件名称查找本地已注册组件，不能直接把名称当作模块路径导入。 */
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
 * 按原顺序展开菜单树，每个父节点排在子节点前。
 * @param {Object[]} nodes 菜单节点
 * @returns {Object[]} 按父子顺序展开的菜单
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
 * 检查菜单路径是否指向站内，拒绝协议相对地址和带参数的路径。
 * @param {string} path 菜单路径
 * @returns {boolean} 路径是否合法
 */
export function isInternalPath(path) {
  return typeof path === 'string' && /^\/(?!\/)[A-Za-z0-9/_-]*$/.test(path)
}

/**
 * 隐藏菜单仍可访问；按钮与未知组件都不能生成页面路由。
 * @param {Object[]} menus 菜单树
 * @param {Object} capabilities 账号权限和数据范围
 * @returns {Object[]} 允许注册的菜单
 */
export function allowedPages(menus, capabilities) {
  // 1. 展开整棵菜单树，保留已授权的隐藏页面。
  return flattenMenus(menus).filter((node) => {
    // 2. 仅接受启用的站内菜单，并按本地登记的权限及数据范围筛选。
    if (!Object.hasOwn(pageRegistry, node.component)) {
      return false
    }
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
