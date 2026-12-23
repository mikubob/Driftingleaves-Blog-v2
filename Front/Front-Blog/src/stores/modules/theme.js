/**
 * 博客主题管理
 * 记录明暗主题选择，同步更新页面的主题标记。
 */
import { defineStore } from 'pinia'
import { computed, onScopeDispose, ref, watch } from 'vue'

/**
 * 保存页面主题偏好，Store 销毁时移除系统主题监听。
 * @param {import('pinia').Pinia} [pinia] 指定的状态管理实例
 * @returns {import('pinia').Store} 主题状态和切换方法
 */
export const useThemeStore = defineStore(
  'theme',
  () => {
    const mode = ref('auto')
    const media = window.matchMedia('(prefers-color-scheme: dark)')
    const systemDark = ref(media.matches)
    const isDark = computed(
      () => mode.value === 'dark' || (mode.value === 'auto' && systemDark.value)
    )

    /**
     * 将当前深色状态应用到页面根元素。
     * @returns {void}
     */
    function applyTheme() {
      document.documentElement.classList.toggle('dark', isDark.value)
    }

    /**
     * 按当前显示效果切换到明亮或深色模式。
     * @returns {void}
     */
    function toggle() {
      mode.value = isDark.value ? 'light' : 'dark'
    }

    function systemChanged(event) {
      systemDark.value = event.matches
    }

    watch(isDark, applyTheme, { flush: 'sync' })
    media.addEventListener('change', systemChanged)
    onScopeDispose(() => media.removeEventListener('change', systemChanged))
    return { mode, isDark, toggle, applyTheme }
  },
  {
    persist: {
      key: 'dl-blog-theme',
      pick: ['mode'],
      storage: {
        getItem(key) {
          try {
            return localStorage.getItem(key)
          } catch {
            return null
          }
        },
        setItem(key, value) {
          try {
            localStorage.setItem(key, value)
          } catch {
            // 浏览器禁用存储时只保留本页偏好。
          }
        }
      },
      // 首屏脚本直接读取主题名，不能写成 JSON。
      serializer: {
        serialize: ({ mode }) => mode,
        deserialize: (value) => ({ mode: value === 'light' || value === 'dark' ? value : 'auto' })
      },
      // 恢复偏好后再应用，避免系统主题覆盖首屏颜色。
      afterHydrate: ({ store }) => store.applyTheme()
    }
  }
)
