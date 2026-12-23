/**
 * 博客主题测试
 * 验证偏好恢复、系统主题变化和销毁后的监听清理。
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { createApp, nextTick } from 'vue'
import { createPinia } from 'pinia'
import piniaPluginPersistedstate from 'pinia-plugin-persistedstate'
import { useThemeStore } from '../src/stores/modules/theme.js'

/** 使用真实 Pinia 插件，只替代浏览器存储和系统主题事件。 */
function setupTheme(t, storage) {
  const media = new EventTarget()
  media.matches = false
  const classes = new Set()
  const classList = {
    toggle(name, enabled) {
      if (enabled) {
        classes.add(name)
      } else {
        classes.delete(name)
      }
    }
  }
  const browser = {
    window: { matchMedia: () => media },
    document: { documentElement: { classList } },
    localStorage: storage
  }
  for (const [key, value] of Object.entries(browser)) {
    const previous = Object.getOwnPropertyDescriptor(globalThis, key)
    Object.defineProperty(globalThis, key, { configurable: true, value })
    t.after(() => {
      if (previous) {
        Object.defineProperty(globalThis, key, previous)
      } else {
        delete globalThis[key]
      }
    })
  }
  const pinia = createPinia().use(piniaPluginPersistedstate)
  createApp({}).use(pinia)
  return { store: useThemeStore(pinia), media, classes }
}

test('恢复首屏主题，切换后仍保存纯字符串', async (t) => {
  const values = new Map([['dl-blog-theme', 'dark']])
  const { store, classes } = setupTheme(t, {
    getItem: (key) => values.get(key),
    setItem: (key, value) => values.set(key, value)
  })
  assert.equal(classes.has('dark'), true)
  store.toggle()
  await nextTick()
  assert.equal(values.get('dl-blog-theme'), 'light')
  assert.equal(classes.has('dark'), false)
  store.mode = 'auto'
  await nextTick()
  assert.equal(values.get('dl-blog-theme'), 'auto')
  store.$dispose()
})

test('非法偏好跟随系统，销毁后停止监听', async (t) => {
  const { store, media, classes } = setupTheme(t, { getItem: () => 'invalid' })
  assert.equal(store.mode, 'auto')
  media.dispatchEvent(Object.assign(new Event('change'), { matches: true }))
  await nextTick()
  assert.equal(classes.has('dark'), true)
  store.$dispose()
  media.dispatchEvent(Object.assign(new Event('change'), { matches: false }))
  assert.equal(store.isDark, true)
})

test('存储不可用时仍能切换当前页面主题', async (t) => {
  function denied() {
    throw new Error('禁止存储')
  }
  const { store, classes } = setupTheme(t, { getItem: denied, setItem: denied })
  assert.equal(store.mode, 'auto')
  store.toggle()
  await nextTick()
  assert.equal(classes.has('dark'), true)
  store.$dispose()
})
