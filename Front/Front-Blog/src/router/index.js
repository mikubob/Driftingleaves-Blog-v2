/**
 * 博客路由配置模块 - 注册前台全部公开阅读页、账号中心页与 404 兜底路由
 * 统一管理页面按需懒加载、滚动位置恢复、受保护路由会话恢复守卫以及未匹配路径安全上报。
 */
import { createRouter, createWebHistory } from 'vue-router'
import { apiRoot, reportNotFound } from '@/utils/request.js'
import { ensureSessionRestored } from '@/stores/session.js'

/**
 * 博客前台 Vue Router 实例
 * 所有视图组件均采用动态导入按需加载，减少首屏包体积。
 *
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
   * 路由切换时的滚动定位策略
   * 优先恢复浏览器前进/后退的历史位置；同页面内锚点跳转交由文章正文模块自行平滑滚动。
   *
   * @param {object} to 目标路由对象
   * @param {object} from 来源路由对象
   * @param {object|null} saved 浏览器保存的历史滚动坐标
   * @returns {object|false} 目标滚动位置或返回 false 跳过默认滚动
   */
  scrollBehavior(to, from, saved) {
    // 1. 浏览器前进/后退时优先恢复原有滚动位置
    if (saved) {
      return saved
    }
    // 2. 同页锚点变更交给文章锚点组合式函数平滑滚动
    if (to.path === from.path && to.hash) {
      return false
    }
    // 3. 普通页面跳转默认回到顶部
    return { top: 0 }
  },
})

// 前置守卫：仅在依赖登录态的页面（如登录页、个人中心）等待首次会话恢复，公开页与订阅确认页直接放行。
router.beforeEach(async (to) => {
  const needsSession = to.matched.some((record) => record.meta.requiresSession)
  if (needsSession) {
    await ensureSessionRestored()
  }
  return true
})

// 后置钩子：仅在导航成功落入 404 未匹配页面后上报一次，忽略被中断或取消的导航。
router.afterEach((to, _from, failure) => {
  if (!failure && to.name === 'not-found') {
    void reportNotFound(apiRoot, 'blog')
  }
})
