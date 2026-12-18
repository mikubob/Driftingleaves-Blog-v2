import { createApp } from 'vue'
import { ElLoading } from 'element-plus'
import 'element-plus/es/components/loading/style/css'
import '@/assets/styles/element-focus.scss'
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

const app = createApp(App)
app.onUnmount(installAdminMotion())
app.onUnmount(closeSessionChannel)
const pinia = createPinia()
pinia.use(piniaPluginPersistedstate)
app.use(pinia)
app.onUnmount(() => disposePinia(pinia))
useThemeStore(pinia)
app.directive('loading', ElLoading.directive)
/**
 * 恢复登录信息后挂载管理端。
 * @returns {Promise<void>}
 */
async function bootstrap() {
  // 1. OAuth 完成页先处理一次性票据。
  if (location.pathname !== '/oauth/complete') {
    await restoreSession()
  }
  // 2. 会话核验通过后先注册菜单，确保首次导航能匹配动态页面。
  if (session.ready) {
    registerMenuRoutes()
  }
  app.use(router).mount('#app')
}
bootstrap()
