/**
 * 简历端应用入口模块 - 负责创建 Vue 实例、挂载全局样式与状态管理
 * 初始化 Pinia 持久化插件与全局指针交互动效，并将根组件挂载至页面容器。
 */
import { createPinia } from 'pinia'
import piniaPluginPersistedstate from 'pinia-plugin-persistedstate'
import { createApp } from 'vue'
import App from './App.vue'
import 'github-markdown-css/github-markdown.css'
import './assets/styles/main.scss'
import { installCvMotion } from './utils/motion.js'

// 1. 创建 Vue 应用实例并注册全局按压回弹动效（卸载时自动清理监听）
const app = createApp(App)
app.onUnmount(installCvMotion())
// 2. 初始化 Pinia 状态管理并启用持久化插件，供主题偏好存储使用
const pinia = createPinia()
pinia.use(piniaPluginPersistedstate)
app.use(pinia)
// 3. 将应用挂载至页面根节点
app.mount('#app')
