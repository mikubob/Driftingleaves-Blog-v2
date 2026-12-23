/**
 * 主页主题管理
 * 维护明暗模式和用户偏好，将主题变化同步到页面。
 */
import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

/**
 * 获取主页主题状态，手动偏好优先于系统配色。
 * @param {import("pinia").Pinia} [pinia] 当前应用的 Pinia 实例
 * @returns {import("pinia").Store} 主页主题状态和同步方法
 */
export const useThemeStore = defineStore(
  'theme',
  () => {
    // 1. 读取系统配色，未指定手动偏好时跟随系统。
    const scheme = window.matchMedia('(prefers-color-scheme: dark)')
    const systemDark = ref(scheme.matches)
    const preferredTheme = ref(null)
    const theme = computed(() => preferredTheme.value ?? (systemDark.value ? 'dark' : 'light'))

    /**
     * 根据当前生效的主题切换手动偏好。
     * @returns {void}
     */
    function toggleTheme() {
      preferredTheme.value = theme.value === 'dark' ? 'light' : 'dark'
    }

    /**
     * 更新系统配色，保留用户手动选择。
     * @param {MediaQueryListEvent} event 系统配色变化事件
     * @returns {void}
     */
    function followSystem(event) {
      systemDark.value = event.matches
    }

    /**
     * 挂载时重新读取配色并监听系统变化。
     * @returns {void}
     */
    function startSync() {
      systemDark.value = scheme.matches
      scheme.addEventListener('change', followSystem)
    }

    /**
     * 卸载时移除系统配色监听。
     * @returns {void}
     */
    function stopSync() {
      scheme.removeEventListener('change', followSystem)
    }

    return { preferredTheme, theme, toggleTheme, startSync, stopSync }
  },
  {
    // 2. 仅持久化手动偏好，存储受限时仍可在当前页面切换。
    persist: {
      key: 'dl-home-theme',
      storage: {
        /**
         * 读取首屏脚本使用的主题字符串。
         * @param {string} key 主题存储键
         * @returns {string|null} 已保存的偏好，未保存或读取失败时为 null
         */
        getItem(key) {
          try {
            return localStorage.getItem(key)
          } catch {
            return null
          }
        },
        /**
         * 保存用户手动选择的配色。
         * @param {string} key 主题存储键
         * @param {string} value 主题名称
         * @returns {void}
         */
        setItem(key, value) {
          try {
            localStorage.setItem(key, value)
          } catch {
            // 禁用存储时仍保留本页偏好。
          }
        }
      },
      // 3. 与挂载前的首屏脚本共用纯字符串格式。
      serializer: {
        /**
         * 提取手动偏好，保持首屏可直接读取的格式。
         * @param {{preferredTheme: string|null}} state 主题状态
         * @returns {string|null} 手动选择的主题
         */
        serialize({ preferredTheme }) {
          return preferredTheme
        },
        /**
         * 恢复有效偏好，遇到其他值时跟随系统。
         * @param {string} value 已保存的主题名称
         * @returns {{preferredTheme: string|null}} 恢复的主题状态
         */
        deserialize(value) {
          return { preferredTheme: value === 'light' || value === 'dark' ? value : null }
        }
      }
    }
  }
)
