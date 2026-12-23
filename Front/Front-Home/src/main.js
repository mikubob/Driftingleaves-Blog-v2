/**
 * 主页初始化
 * 注册状态持久化插件和交互动效，应用卸载时移除动效监听。
 */
import { createPinia } from 'pinia'
import piniaPluginPersistedstate from 'pinia-plugin-persistedstate'
import { createApp } from 'vue'
import App from './App.vue'
import './assets/styles/main.scss'
import { installHomeMotion } from './utils/motion.js'

const app = createApp(App)
app.onUnmount(installHomeMotion())
const pinia = createPinia()
pinia.use(piniaPluginPersistedstate)
app.use(pinia)
app.mount('#app')
