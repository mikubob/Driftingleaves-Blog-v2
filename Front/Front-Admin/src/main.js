/**
 * 管理端应用入口模块 - 负责初始化 Vue 实例、Pinia 状态持久化、主题同步、交互动效及会话恢复后挂载路由
 * 启动顺序严格控制在“先核验登录会话、再注册动态菜单路由、最后挂载路由视图”，防止首次导航落入 404
 */
import { createApp } from 'vue'
import { ElLoading } from 'element-plus'
import 'element-plus/es/components/loading/style/css'
import App from '@/App.vue'
import router, { registerMenuRoutes } from '@/router/index.js'
import { closeSessionChannel, restoreSession, session } from '@/stores/session.js'
import '@/assets/styles/ali-iconfont.css'
import '@/assets/styles/main.scss'
import '@/assets/styles/style.scss'
import { createPinia, disposePinia } from 'pinia'
import piniaPluginPersistedstate from 'pinia-plugin-persistedstate'
import { useThemeStore } from '@/stores/index.js'
import { installAdminMotion } from '@/utils/motion.js'

// 1. 创建应用实例，并注册全局交互动效与会话广播通道的卸载清理钩子
const app = createApp(App)
app.onUnmount(installAdminMotion())
app.onUnmount(closeSessionChannel)

// 2. 初始化 Pinia 状态管理与持久化插件，预热主题 Store 并注册全局 loading 指令
const pinia = createPinia()
pinia.use(piniaPluginPersistedstate)
app.use(pinia)
app.onUnmount(() => disposePinia(pinia))
useThemeStore(pinia)
app.directive('loading', ElLoading.directive)

/**
 * 管理端启动引导函数
 * 完成会话恢复与动态菜单注册后再安装 Vue Router 并挂载应用，保证刷新任意菜单路径均可直接命中
 *
 * @returns {Promise<void>}
 */
async function bootstrap() {
  // 1. OAuth 回调完成页需自行消费一次性票据，跳过常规会话恢复；其余页面先向后端核验登录态
  if (location.pathname !== '/oauth/complete') {
    await restoreSession()
  }
  // 2. 若会话核验通过，在安装路由前先注册当前账号有权访问的动态菜单路由
  if (session.ready) {
    registerMenuRoutes()
  }
  // 3. 挂载路由与根组件到页面容器
  app.use(router).mount('#app')
}

bootstrap()
