/**
 * 路由管理模块 - 定义管理端基础静态路由、按权限动态注册菜单路由与全局导航守卫
 * 配合会话状态和本地组件白名单控制页面准入、默认首页跳转、页面标题更新及未知路由上报
 */
import { createRouter, createWebHistory } from 'vue-router'
import { apiRoot, reportNotFound } from '@/utils/request.js'
import { allowedPages, pageRegistry } from '@/router/navigation.js'
import { session } from '@/stores/session.js'
import RequestFailure from '@/components/common/RequestFailure.vue'

/**
 * 管理端 Vue Router 实例
 * 仅预先声明登录页、OAuth 回调页、后台布局壳（含工作台与个人资料）及兜底 404 路由，
 * 其余业务页面在登录核验通过后按当前账号菜单权限动态挂载
 */
const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', name: 'login', component: () => import('@/views/Login.vue') },
    { path: '/oauth/complete', component: () => import('@/views/OAuthComplete.vue') },
    {
      path: '/',
      name: 'admin',
      component: () => import('@/views/AdminLayout.vue'),
      children: [
        {
          path: '',
          name: 'welcome',
          component: () => import('@/views/Welcome.vue'),
          meta: { title: '工作台' },
        },
        {
          path: 'account',
          name: 'account',
          component: () => import('@/views/Account.vue'),
          meta: { title: '个人资料' },
        },
      ],
    },
    {
      path: '/:pathMatch(.*)*',
      name: 'not-found',
      component: RequestFailure,
      meta: { title: '页面不存在' },
    },
  ],
})

/**
 * 保存已注册动态路由的注销函数集合，便于重新登录或切号时彻底清理旧路由
 */
const removeRoutes = []

/**
 * 按当前会话菜单与权限重新注册动态页面路由
 * 先清空上一轮注册的动态路由，再仅挂载命中本地组件白名单且具备访问权限的菜单页面
 *
 * @returns {void}
 */
export function registerMenuRoutes() {
  // 1. 注销上次注册的全部动态路由，避免切号或权限变更后残留旧入口
  removeRoutes.splice(0).forEach((remove) => remove())

  // 2. 遍历通过本地白名单与权限范围检查的菜单节点，依次注册为 admin 的子路由
  for (const node of allowedPages(session.menus, session.capabilities)) {
    const page = pageRegistry[node.component]
    removeRoutes.push(
      router.addRoute('admin', {
        path: node.path.slice(1),
        name: `menu-${node.menuId}`,
        component: page.load,
        meta: {
          title: node.menuName,
          componentKey: node.component,
          keepAlive: node.keepAlive === 1,
        },
      }),
    )

    // 3. 若账号拥有文章列表权限，则同步挂载文章编辑页并记录返回列表的路由名
    if (node.component === 'content/article/index') {
      removeRoutes.push(
        router.addRoute('admin', {
          path: `${node.path.slice(1)}/edit/:id?`,
          name: 'article-editor',
          component: () => import('@/views/ArticleEditor.vue'),
          meta: {
            title: '文章编辑',
            componentKey: node.component,
            articleListRoute: `menu-${node.menuId}`,
          },
        }),
      )
    }
  }
}

/**
 * 计算登录成功后默认进入的首选页面路径
 * 优先进入统计总览页；无统计权限时进入第一个可见菜单页；均不存在时回退工作台首页
 *
 * @returns {string} 目标首页路由路径
 */
export function firstPage() {
  const pages = allowedPages(session.menus, session.capabilities)
  return (
    pages.find((node) => node.component === 'statistics/overview/index')?.path ||
    pages.find((node) => node.isVisible === 1)?.path ||
    '/'
  )
}

// 全局前置导航守卫：统一处理未登录拦截、已登录跳过登录页、动态页面二次鉴权与文档标题更新
router.beforeEach((to) => {
  // 1. 放行第三方授权回调页，由该页面自行校验并兑换一次性票据
  if (to.path === '/oauth/complete') {
    return true
  }
  // 2. 根据会话就绪状态分流：未登录跳转登录页，已登录访问登录页则转入默认首页
  if (!session.ready && to.name !== 'login') {
    return { name: 'login' }
  }
  if (session.ready && to.name === 'login') {
    return firstPage()
  }
  // 3. 进入动态菜单页前再次核对当前账号菜单范围，无权访问时回退工作台
  if (to.meta.componentKey) {
    const permitted = allowedPages(session.menus, session.capabilities).some(
      (node) => node.component === to.meta.componentKey,
    )
    if (!permitted) {
      return '/'
    }
  }
  // 4. 同步更新浏览器标签页标题
  document.title = `${to.meta.title || '管理控制台'} · Drifting Leaves`
  return true
})

// 全局后置钩子：成功落入 404 页面时向后端安全审计接口上报未知路由（第三个参数为导航失败对象）
router.afterEach((...args) => {
  const [to, , failure] = args
  if (!failure && to.name === 'not-found') {
    void reportNotFound(apiRoot, 'admin')
  }
})

export default router
