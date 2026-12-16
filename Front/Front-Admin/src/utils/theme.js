import { createApp } from 'vue'
import { createPinia, getActivePinia, storeToRefs } from 'pinia'
import piniaPluginPersistedstate from 'pinia-plugin-persistedstate'
import { useThemeStore } from '../stores/index.js'

/**
 * 优先使用当前应用的主题状态。
 * @returns {Object} 主题状态与切换方法
 */
function getThemeStore() {
  const active = getActivePinia()
  if (active) {
    return useThemeStore(active)
  }

  // 单独加载主题模块时也要安装插件，避免影响其他应用实例。
  const pinia = createPinia()
  pinia.use(piniaPluginPersistedstate)
  createApp({}).use(pinia)
  return useThemeStore(pinia)
}

const store = getThemeStore()
export const { isDark } = storeToRefs(store)
/**
 * 切换并保存当前应用的主题。
 * @returns {void}
 */
export const toggleTheme = store.toggleTheme
