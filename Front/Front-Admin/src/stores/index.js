import { defineStore } from 'pinia'
import { computed, onScopeDispose, ref, watchEffect } from 'vue'

const key = 'dl-admin-theme'
// 插件也会订阅跨标签页的状态变化，只允许手动切换时同步写入。
let saving = false
const storage = {
  getItem(key) {
    try {
      return localStorage.getItem(key)
    } catch {
      return null
    }
  },
  setItem(key, value) {
    if (!saving || !value) {
      return
    }
    try {
      localStorage.setItem(key, value)
    } catch {
      // 禁用存储时保留本页选择。
    }
  }
}

const serializer = {
  serialize({ preference }) {
    return preference
  },
  deserialize(value) {
    return { preference: value === 'light' || value === 'dark' ? value : null }
  }
}

/**
 * 未手动选择主题时跟随系统，只有用户切换时才保存。
 * @param {import('pinia').Pinia} [pinia] 所属应用的 Pinia 实例
 * @returns {Object} 主题偏好、当前明暗状态和切换方法
 */
export const useThemeStore = defineStore(
  'theme',
  () => {
    // 1. 没有本地偏好时采用系统主题。
    const media = window.matchMedia('(prefers-color-scheme: dark)')
    const systemDark = ref(media.matches)
    const preference = ref(null)
    const isDark = computed(() =>
      preference.value === null ? systemDark.value : preference.value === 'dark'
    )

    /**
     * 同步系统深色模式。
     * @param {MediaQueryListEvent} event 系统主题变化
     * @returns {void}
     */
    function syncSystem(event) {
      systemDark.value = event.matches
    }

    /**
     * 读取其他标签页更新的主题偏好。
     * @param {StorageEvent} event 跨页存储变化
     * @returns {void}
     */
    function syncStorage(event) {
      if (event.key === key || event.key === null) {
        preference.value = serializer.deserialize(storage.getItem(key)).preference
      }
    }

    // 2. 同步系统和其他标签页的变化，销毁时解除监听。
    media.addEventListener('change', syncSystem)
    window.addEventListener('storage', syncStorage)
    onScopeDispose(() => {
      media.removeEventListener('change', syncSystem)
      window.removeEventListener('storage', syncStorage)
    })
    watchEffect(() => document.documentElement.classList.toggle('dark', isDark.value), {
      flush: 'sync'
    })

    /**
     * 切换明暗主题并保存手动选择。
     * @returns {void}
     */
    function toggleTheme() {
      preference.value = isDark.value ? 'light' : 'dark'
      // 3. 仅在手动切换期间允许持久化，避免跨页反复写入。
      saving = true
      try {
        this.$persist()
      } finally {
        saving = false
      }
    }

    return { preference, isDark, toggleTheme }
  },
  { persist: { key, storage, serializer, pick: ['preference'] } }
)
