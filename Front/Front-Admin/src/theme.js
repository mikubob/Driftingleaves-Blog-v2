import { computed, ref, watchEffect } from 'vue'

const storageKey = 'dl-admin-theme'
const systemTheme = window.matchMedia('(prefers-color-scheme: dark)')
const systemDark = ref(systemTheme.matches)

function readThemePreference() {
  try {
    const saved = localStorage.getItem(storageKey)
    return saved === 'light' || saved === 'dark' ? saved : null
  } catch {
    return null
  }
}

const themePreference = ref(readThemePreference())
export const isDark = computed(() =>
  themePreference.value === null ? systemDark.value : themePreference.value === 'dark',
)

/** 切换并保存管理端主题。 */
export function toggleTheme() {
  const nextTheme = isDark.value ? 'light' : 'dark'
  themePreference.value = nextTheme
  try {
    localStorage.setItem(storageKey, nextTheme)
  } catch {
    // 禁用存储时保留本页选择。
  }
}

systemTheme.addEventListener('change', (event) => {
  systemDark.value = event.matches
})

window.addEventListener('storage', (event) => {
  if (event.key === storageKey || event.key === null) {
    themePreference.value = readThemePreference()
  }
})

watchEffect(() => document.documentElement.classList.toggle('dark', isDark.value), { flush: 'sync' })
