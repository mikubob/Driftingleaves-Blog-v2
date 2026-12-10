import { computed, ref, watchEffect } from 'vue'

const storageKey = 'dl-admin-theme'
const systemTheme = window.matchMedia('(prefers-color-scheme: dark)')
const systemDark = ref(systemTheme.matches)

export const themeModes = { system: '跟随系统', light: '浅色', dark: '深色' }

function readThemeMode() {
  try {
    const saved = localStorage.getItem(storageKey)
    return Object.hasOwn(themeModes, saved) ? saved : 'system'
  } catch {
    return 'system'
  }
}

export const themeMode = ref(readThemeMode())
export const isDark = computed(() =>
  themeMode.value === 'system' ? systemDark.value : themeMode.value === 'dark',
)

/** 切换并保存管理端主题。 */
export function setThemeMode(mode) {
  themeMode.value = mode
  try {
    localStorage.setItem(storageKey, mode)
  } catch {
    // 禁用存储时保留本页选择。
  }
}

systemTheme.addEventListener('change', (event) => {
  systemDark.value = event.matches
})

window.addEventListener('storage', (event) => {
  if (event.key === storageKey || event.key === null) {
    themeMode.value = readThemeMode()
  }
})

watchEffect(() => document.documentElement.classList.toggle('dark', isDark.value), { flush: 'sync' })
