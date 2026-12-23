/**
 * 主题状态存储模块 - 基于 Pinia 管理管理端明暗主题偏好、系统主题跟随与跨标签页同步
 * 未手动切换时自动跟随操作系统深色模式，仅在用户主动切换时持久化到 localStorage 避免多余写入
 */
import { defineStore } from 'pinia'
import { computed, onScopeDispose, ref, watchEffect } from 'vue'

/**
 * 主题偏好在 localStorage 中使用的存储键名
 */
const key = 'dl-admin-theme'

/**
 * 持久化写入开关
 * pinia-plugin-persistedstate 会响应状态变化触发写盘，这里仅允许手动切换主题时放行写入，避免跨标签页同步循环写回
 */
let saving = false

/**
 * 带异常保护与写入门控的自定义存储适配器
 * 在浏览器禁用本地存储时安全降级为内存态，不影响本页正常切换主题
 */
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

/**
 * 主题偏好序列化器
 * 仅接受 light 与 dark 两种合法值，其余值一律反序列化为 null（表示跟随系统）
 */
const serializer = {
  serialize({ preference }) {
    return preference
  },
  deserialize(value) {
    return { preference: value === 'light' || value === 'dark' ? value : null }
  }
}

/**
 * 管理端明暗主题 Pinia Store
 * 负责监听系统色彩方案与跨标签页存储变更，并将最终明暗结果同步到文档根节点 dark 类名
 *
 * @param {import('pinia').Pinia} [pinia] 所属应用的 Pinia 实例
 * @returns {{ preference: import('vue').Ref<'light'|'dark'|null>, isDark: import('vue').ComputedRef<boolean>, toggleTheme: () => void }} 主题偏好、当前明暗计算属性与切换方法
 */
export const useThemeStore = defineStore(
  'theme',
  () => {
    // 1. 初始化系统深色模式媒体查询与用户偏好，未手动指定时跟随系统主题
    const media = window.matchMedia('(prefers-color-scheme: dark)')
    const systemDark = ref(media.matches)
    const preference = ref(null)
    const isDark = computed(() =>
      preference.value === null ? systemDark.value : preference.value === 'dark'
    )

    /**
     * 响应操作系统明暗模式切换事件
     *
     * @param {MediaQueryListEvent} event 媒体查询变更事件
     * @returns {void}
     */
    function syncSystem(event) {
      systemDark.value = event.matches
    }

    /**
     * 响应其他同源标签页修改主题偏好，刷新当前页偏好状态
     *
     * @param {StorageEvent} event 浏览器跨标签页存储变更事件
     * @returns {void}
     */
    function syncStorage(event) {
      if (event.key === key || event.key === null) {
        preference.value = serializer.deserialize(storage.getItem(key)).preference
      }
    }

    // 2. 注册系统主题与跨页存储监听，实时同步 html.dark 类名，并在作用域销毁时释放监听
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
     * 手动切换明暗主题并将选择持久化到本地存储
     *
     * @returns {void}
     */
    function toggleTheme() {
      preference.value = isDark.value ? 'light' : 'dark'
      // 3. 仅在手动切换期间打开写入门控，持久化完成后立即复位防止跨页重复写盘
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
