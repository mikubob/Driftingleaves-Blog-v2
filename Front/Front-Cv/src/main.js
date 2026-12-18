import { createPinia } from 'pinia'
import piniaPluginPersistedstate from 'pinia-plugin-persistedstate'
import { createApp } from 'vue'
import App from './App.vue'
import 'github-markdown-css/github-markdown.css'
import './assets/styles/main.scss'
import { installCvMotion } from './utils/motion.js'

const app = createApp(App)
app.onUnmount(installCvMotion())
const pinia = createPinia()
pinia.use(piniaPluginPersistedstate)
app.use(pinia)
app.mount('#app')
