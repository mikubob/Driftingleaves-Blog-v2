/**
 * 主页主题测试
 * 检查偏好无效或存储不可用时如何跟随系统主题。
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { createApp, nextTick } from 'vue'
import { createPinia } from 'pinia'
import persistedState from 'pinia-plugin-persistedstate'
import { useThemeStore } from '../src/stores/index.js'

/** 使用真实持久化插件，只替换浏览器的系统主题和存储接口。 */
function setupTheme(t, storage) {
  const scheme = new EventTarget()
  scheme.matches = false
  for (const [key, value] of Object.entries({
    window: { matchMedia: () => scheme },
    localStorage: storage
  })) {
    const original = Object.getOwnPropertyDescriptor(globalThis, key)
    Object.defineProperty(globalThis, key, { configurable: true, value })
    t.after(() => {
      if (original) {
        Object.defineProperty(globalThis, key, original)
      } else {
        delete globalThis[key]
      }
    })
  }

  const pinia = createPinia().use(persistedState)
  createApp({}).use(pinia)
  const store = useThemeStore(pinia)
  store.startSync()
  return {
    store,
    changeSystem(matches) {
      scheme.matches = matches
      scheme.dispatchEvent(Object.assign(new Event('change'), { matches }))
    }
  }
}

test('恢复首屏纯字符串，切换后仍按原格式保存', async (t) => {
  const values = new Map([['dl-home-theme', 'dark']])
  const { store, changeSystem } = setupTheme(t, {
    getItem: (key) => values.get(key),
    setItem: (key, value) => values.set(key, value)
  })
  assert.equal(store.theme, 'dark')
  store.toggleTheme()
  changeSystem(true)
  await nextTick()
  assert.equal(store.theme, 'light')
  assert.equal(values.get('dl-home-theme'), 'light')
  store.toggleTheme()
  await nextTick()
  assert.equal(values.get('dl-home-theme'), 'dark')
})

test('无效偏好跟随系统，不写入系统主题，停止同步后不再响应', async (t) => {
  const writes = []
  const { store, changeSystem } = setupTheme(t, {
    getItem: () => '{"theme":"dark"}',
    setItem: (...args) => writes.push(args)
  })
  assert.equal(store.preferredTheme, null)
  assert.equal(store.theme, 'light')
  changeSystem(true)
  await nextTick()
  assert.equal(store.theme, 'dark')
  assert.deepEqual(writes, [])
  store.stopSync()
  changeSystem(false)
  assert.equal(store.theme, 'dark')
})

test('无法读写存储时仍能跟随系统并保留本页手动选择', async (t) => {
  function blocked() {
    throw new Error('存储已禁用')
  }
  const { store, changeSystem } = setupTheme(t, { getItem: blocked, setItem: blocked })
  changeSystem(true)
  assert.equal(store.theme, 'dark')
  store.toggleTheme()
  await nextTick()
  changeSystem(false)
  changeSystem(true)
  assert.equal(store.theme, 'light')
})
