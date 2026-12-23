/**
 * 简历端主题状态管理模块 - 负责深浅色主题切换、系统配色同步与本地持久化
 * 手动选择的主题优先于系统深色模式，并与首屏防闪烁脚本共用纯字符串存储格式。
 */
import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

/**
 * 主题持久化配置
 * 与首屏脚本共用纯字符串格式，浏览器禁用 localStorage 时容错降级为仅当前页有效。
 */
const persist = {
  key: 'dl-cv-theme',
  storage: {
    /**
     * 读取与首屏脚本共用的主题偏好
     *
     * @param {string} key 主题存储键
     * @returns {string|null} 存储不可用或无偏好时返回 null
     */
    getItem(key) {
      try {
        return localStorage.getItem(key)
      } catch {
        return null
      }
    },
    /**
     * 保存主题偏好，写入失败时保留本页选择
     *
     * @param {string} key 主题存储键
     * @param {string} value 主题名称
     * @returns {void}
     */
    setItem(key, value) {
      try {
        localStorage.setItem(key, value)
      } catch {
        // 写入失败不影响本页切换
      }
    }
  },
  serializer: {
    /**
     * 按首屏脚本使用的纯文本格式保存主题
     *
     * @param {{preferredTheme: string|null}} state 主题状态
     * @returns {string|null} 用户偏好
     */
    serialize: ({ preferredTheme }) => preferredTheme,
    /**
     * 仅恢复浅色或深色偏好，其他值交给系统决定
     *
     * @param {string} value 存储值
     * @returns {{preferredTheme: string|null}} 恢复的偏好
     */
    deserialize(value) {
      return { preferredTheme: value === 'light' || value === 'dark' ? value : null }
    }
  }
}

/**
 * 管理简历主题，手动选择优先于系统配色
 *
 * 维护用户手动偏好与系统深色模式匹配状态，并在挂载期间监听系统配色变化、
 * 实时同步根元素的 data-theme 属性。
 *
 * @param {import("pinia").Pinia} [pinia] 当前应用的 Pinia 实例
 * @returns {import("pinia").Store} 主题状态和同步方法
 */
export const useThemeStore = defineStore(
  'theme',
  () => {
    // 1. 分开记录手动偏好和系统配色，系统变化不覆盖手动选择
    const colorScheme = window.matchMedia('(prefers-color-scheme: dark)')
    const preferredTheme = ref(null)
    const systemDark = ref(colorScheme.matches)
    const theme = computed(() => preferredTheme.value ?? (systemDark.value ? 'dark' : 'light'))

    // 2. 页面挂载时同步根元素，卸载时解除系统监听
    /**
     * 更新系统配色并应用当前生效的主题
     *
     * @param {MediaQueryList|MediaQueryListEvent} event 系统深色模式匹配结果
     * @returns {void}
     */
    function followSystemTheme(event) {
      systemDark.value = event.matches
      document.documentElement.dataset.theme = theme.value
    }

    /**
     * 应用初始主题并监听系统配色变化
     *
     * @returns {void}
     */
    function startSync() {
      // 1. 立即同步一次当前主题到根元素
      followSystemTheme(colorScheme)
      // 2. 注册系统配色变化监听
      colorScheme.addEventListener('change', followSystemTheme)
    }

    /**
     * 停止监听系统配色变化
     *
     * @returns {void}
     */
    function stopSync() {
      colorScheme.removeEventListener('change', followSystemTheme)
    }

    // 3. 手动切换时更新偏好，持久化插件负责保存
    /**
     * 根据当前显示的主题切换深浅色
     *
     * @returns {void}
     */
    function toggleTheme() {
      // 1. 基于当前生效主题取反并写入手动偏好
      preferredTheme.value = theme.value === 'dark' ? 'light' : 'dark'
      // 2. 立即更新文档根元素属性以切换界面配色
      document.documentElement.dataset.theme = theme.value
    }

    return { preferredTheme, theme, startSync, stopSync, toggleTheme }
  },
  { persist }
)
