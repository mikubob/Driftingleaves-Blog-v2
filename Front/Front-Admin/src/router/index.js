import { createRouter, createWebHistory } from 'vue-router'
import { apiRoot } from '@/utils/request.js'
import { reportNotFound } from '@/utils/notFound.mjs'
import { allowedPages, pageRegistry } from '@/router/navigation.js'
import { session } from '@/stores/session.js'
import { mobileAuthorizationPath, readMobileAuthorization } from '@/utils/mobile-authorization.js'
import RequestFailure from '@/components/common/RequestFailure.vue'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', name: 'login', component: () => import('@/views/Login.vue') },
    { path: '/oauth/complete', component: () => import('@/views/OAuthComplete.vue') },
    { path: mobileAuthorizationPath, component: () => import('@/views/MobileAuthorize.vue') },
    { path: '/mobile/complete', component: () => import('@/views/MobileComplete.vue') },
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

const removeRoutes = []
/**
 * 替换动态路由，只注册当前账号可访问且已在本地登记的菜单页面。
 * @returns {void}
 */
export function registerMenuRoutes() {
  // 1. 注销上次注册的路由，避免残留旧账号的入口。
  removeRoutes.splice(0).forEach((remove) => remove())
  // 2. 只注册通过本地白名单和权限检查的页面。
  for (const node of allowedPages(session.menus, session.capabilities)) {
    const page = pageRegistry[node.component]
    removeRoutes.push(
      router.addRoute('admin', {
        path: node.path.slice(1),
        name: `menu-${node.menuId}`,
        component: page.load,
        meta: {
          title: node.menuName,
          permission: page.permission,
          all: page.all,
          componentKey: node.component,
          keepAlive: node.keepAlive === 1,
        },
      }),
    )
    // 3. 文章编辑页继承列表权限并记住返回入口。
    if (node.component === 'content/article/index') {
      removeRoutes.push(
        router.addRoute('admin', {
          path: `${node.path.slice(1)}/edit/:id?`,
          name: 'article-editor',
          component: () => import('@/views/ArticleEditor.vue'),
          meta: {
            title: '文章编辑',
            permission: page.permission,
            componentKey: node.component,
            articleListRoute: `menu-${node.menuId}`,
          },
        }),
      )
    }
  }
}

/**
 * 选择登录后的首页，优先进入统计总览，再找第一个可见页面。
 * @returns {string} 首页路径
 */
export function firstPage() {
  const pages = allowedPages(session.menus, session.capabilities)
  return (
    pages.find((node) => node.component === 'statistics/overview/index')?.path ||
    pages.find((node) => node.isVisible === 1)?.path ||
    '/'
  )
}

router.beforeEach((to) => {
  // 1. 让授权页面自行处理一次性参数。
  if (['/oauth/complete', mobileAuthorizationPath, '/mobile/complete'].includes(to.path)) {
    return true
  }
  // 2. 根据登录状态选择入口，优先续接手机授权。
  if (!session.ready && to.name !== 'login') {
    return { name: 'login' }
  }
  if (session.ready && to.name === 'login') {
    return readMobileAuthorization() ? mobileAuthorizationPath : firstPage()
  }
  // 3. 进入动态页面前重新检查当前账号的菜单范围。
  if (to.meta.permission) {
    const permitted = allowedPages(session.menus, session.capabilities).some(
      (node) => node.component === to.meta.componentKey,
    )
    if (!permitted) {
      return '/'
    }
  }
  document.title = `${to.meta.title || '管理控制台'} · Drifting Leaves`
  return true
})

router.afterEach((to, from, failure) => {
  if (!failure && to.name === 'not-found') {
    void reportNotFound(apiRoot, 'admin')
  }
})

export default router
