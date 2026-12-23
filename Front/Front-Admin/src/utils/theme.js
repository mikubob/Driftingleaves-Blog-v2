/**
 * 主题访问封装工具模块 - 向普通组件与测试脚本暴露可直接解构使用的明暗状态与切换函数
 * 优先复用当前已激活应用的 Pinia 实例，在独立加载模块时自动创建隔离的 Pinia 环境并挂载持久化插件
 */
import { createApp } from 'vue'
import { createPinia, getActivePinia, storeToRefs } from 'pinia'
import piniaPluginPersistedstate from 'pinia-plugin-persistedstate'
import { useThemeStore } from '../stores/index.js'

/**
 * 获取当前上下文对应的主题 Store 实例
 * 若应用已初始化 Pinia 则直接复用，避免产生多套主题状态；独立导入时自动创建隔离实例
 *
 * @returns {ReturnType<typeof useThemeStore>} 主题状态 Store 实例
 */
function getThemeStore() {
  // 1. 优先复用当前应用已激活的 Pinia 实例
  const active = getActivePinia()
  if (active) {
    return useThemeStore(active)
  }

  // 2. 单独加载主题模块时创建带持久化插件的临时 Pinia 实例，避免影响其他应用实例
  const pinia = createPinia()
  pinia.use(piniaPluginPersistedstate)
  createApp({}).use(pinia)
  return useThemeStore(pinia)
}

/** 当前上下文的主题 Store 实例 */
const store = getThemeStore()

/**
 * 响应式的当前深色模式状态（true 表示深色主题，false 表示浅色主题）
 */
export const { isDark } = storeToRefs(store)

/**
 * 手动切换明暗主题并将选择持久化到本地存储
 *
 * @returns {void}
 */
export const toggleTheme = store.toggleTheme
