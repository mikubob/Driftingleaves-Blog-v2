/**
 * 应用入口模块 - 初始化 Vue 根实例、Pinia 状态管理、全局交互动效与会话生命周期并挂载前台应用
 * 负责加载基础样式与插件，在挂载前并行触发站点公开数据与会话恢复以降低首屏等待耗时。
 */
import { createApp } from 'vue'
import App from '@/App.vue'
import { router } from '@/router/index.js'
import { disposeSession, restoreSession } from '@/stores/session.js'
import { createPinia, disposePinia } from 'pinia'
import piniaPluginPersistedstate from 'pinia-plugin-persistedstate'
import 'element-plus/es/components/base/style/css'
import '@/assets/styles/ali-iconfont.css'
import '@/assets/styles/main.scss'
import '@/assets/styles/account.scss'
import { installBlogMotion } from '@/utils/motion.js'
import { useBlogStore } from '@/stores'

// 1. 创建 Vue 应用与 Pinia 实例，并挂载状态持久化插件
const app = createApp(App)
const pinia = createPinia()
pinia.use(piniaPluginPersistedstate)
app.use(pinia)

// 2. 安装全局按压/波纹动效，并注册应用卸载时的资源清理钩子
app.onUnmount(installBlogMotion())
app.onUnmount(disposeSession)
app.onUnmount(() => disposePinia(pinia))

/**
 * 启动并挂载博客前台应用
 * 并行预拉取公开站点数据与用户会话，不阻塞公开页面挂载；第三方授权回调页延后会话恢复以优先处理一次性票据。
 *
 * @returns {void}
 */
function bootstrap() {
  // 1. 提前发起站点公开数据初始化，与路由解析并行执行
  void useBlogStore(pinia).init()
  // 2. 非 OAuth 授权完成页并行恢复会话，避免抢占回调页的一次性票据流程
  if (location.pathname !== '/oauth/complete') {
    void restoreSession()
  }
  // 3. 注册路由并等待初始导航就绪后挂载到页面根节点
  app.use(router)
  router.isReady().then(() => app.mount('#app'))
}
bootstrap()
