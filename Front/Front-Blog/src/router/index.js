import { createRouter, createWebHistory } from 'vue-router'
import { apiRoot } from '@/utils/request.js'
import { ensureSessionRestored } from '@/stores/session.js'
import { reportNotFound } from '@/utils/notFound.mjs'

/**
 * 注册博客页面和兜底路由，按需加载页面模块。
 * @type {import('vue-router').Router}
 */
export const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/',
      component: () => import('@/views/Layout/index.vue'),
      children: [
        { path: '', name: 'home', component: () => import('@/views/Home/index.vue'), meta: { title: '博客' } },
        { path: 'articles/:slug', name: 'article', component: () => import('@/views/Article/index.vue'), meta: { title: '文章' } },
        { path: 'category/:slug', component: () => import('@/views/Taxonomy/index.vue'), props: { kind: 'category' }, meta: { title: '分类' } },
        { path: 'tag/:slug', component: () => import('@/views/Taxonomy/index.vue'), props: { kind: 'tag' }, meta: { title: '标签' } },
        { path: 'archive', component: () => import('@/views/Archive/index.vue'), meta: { title: '归档' } },
        { path: 'archive/:month', component: () => import('@/views/Home/index.vue'), meta: { title: '归档文章' } },
        { path: 'author/:userId', component: () => import('@/views/Home/index.vue'), meta: { title: '作者文章' } },
        { path: 'hot', component: () => import('@/views/Hot/index.vue'), meta: { title: '热门文章' } },
        { path: 'links', component: () => import('@/views/Links/index.vue'), meta: { title: '友链' } },
        { path: 'message', component: () => import('@/views/Message/index.vue'), meta: { title: '留言板' } },
        { path: 'about', component: () => import('@/views/About/index.vue'), meta: { title: '关于' } },
        { path: 'category', component: () => import('@/views/Directory/index.vue'), meta: { title: '分类', directory: 'categories', account: true } },
        { path: 'tag', component: () => import('@/views/Directory/index.vue'), meta: { title: '标签', directory: 'tags', account: true } },
        { path: 'authors', component: () => import('@/views/Directory/index.vue'), meta: { title: '作者', directory: 'authors', account: true } },
        { path: 'login', component: () => import('@/views/Login/index.vue'), meta: { title: '登录', account: true, sensitive: true, requiresSession: true } },
        { path: 'account', component: () => import('@/views/Account/index.vue'), meta: { title: '个人中心', account: true, requiresSession: true } },
        { path: 'oauth/complete', component: () => import('@/views/OAuthComplete/index.vue'), meta: { title: '完成授权', account: true, sensitive: true } },
        { path: 'subscription/:action(confirm|unsubscribe)', component: () => import('@/views/Subscription/index.vue'), meta: { title: '邮件订阅', account: true, sensitive: true } },
      ],
    },
    { path: '/:pathMatch(.*)*', name: 'not-found', component: () => import('@/views/NotFound/index.vue') },
  ],
  /**
   * 优先恢复历史位置，同页锚点交给正文处理。
   * @param {object} to 目标路由
   * @param {object} from 来源路由
   * @param {object|null} saved 历史滚动位置
   * @returns {object|false} 目标位置或跳过滚动
   */
  scrollBehavior(to, from, saved) {
    if (saved) {
      return saved
    }
    if (to.path === from.path && to.hash) {
      return false
    }
    return { top: 0 }
  },
})

// 1. 仅在依赖登录态的账号/登录/订阅确认页面等待首次会话恢复，公开页直接放行。
router.beforeEach(async (to) => {
  const needsSession =
    to.matched.some((record) => record.meta.requiresSession) ||
    to.params.action === 'confirm'
  if (needsSession) {
    await ensureSessionRestored()
  }
  return true
})

// 2. 仅在成功进入未匹配页面后上报，忽略取消的导航。
router.afterEach((to, _from, failure) => {
  if (!failure && to.name === 'not-found') {
    void reportNotFound(apiRoot, 'blog')
  }
})
