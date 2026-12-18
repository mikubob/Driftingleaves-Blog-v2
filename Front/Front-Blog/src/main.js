import { createApp } from 'vue'
import App from '@/App.vue'
import { router } from '@/router/index.js'
import { disposeSession, restoreSession } from '@/stores/session.js'
import { createPinia, disposePinia } from 'pinia'
import piniaPluginPersistedstate from 'pinia-plugin-persistedstate'
import 'element-plus/es/components/base/style/css'
import '@/assets/styles/element-focus.scss'
import '@/assets/styles/ali-iconfont.css'
import '@/assets/styles/main.scss'
import '@/assets/styles/account.scss'
import { installBlogMotion } from '@/utils/motion.js'
import { useBlogStore } from '@/stores'

const app = createApp(App)
const pinia = createPinia()
pinia.use(piniaPluginPersistedstate)
app.use(pinia)
app.onUnmount(installBlogMotion())
app.onUnmount(disposeSession)
app.onUnmount(() => disposePinia(pinia))
function bootstrap() {
  // 公开站点数据与会话恢复并行发起，公开页不阻塞挂载。
  void useBlogStore(pinia).init()
  // OAuth 完成页先处理一次性票据。
  if (location.pathname !== '/oauth/complete') {
    void restoreSession()
  }
  app.use(router)
  router.isReady().then(() => app.mount('#app'))
}
bootstrap()
