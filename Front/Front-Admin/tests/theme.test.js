/**
 * 管理端主题测试
 * 检查首屏与运行时主题一致，手动选择可保存。
 */
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { test } from 'node:test'
import { runInNewContext } from 'node:vm'
// 在替换浏览器存储前加载 Pinia，隔离开发工具自己的存储访问。
import { disposePinia, getActivePinia, setActivePinia } from 'pinia'

const html = await readFile(new URL('../index.html', import.meta.url), 'utf8')
const bootScript = html.match(/<script>([\s\S]*?)<\/script>/)[1]

test('管理端首屏和运行时使用相同的主题，手动切换后保存偏好', async (t) => {
  const cases = [
    { saved: null, systemDark: true, expected: true },
    { saved: 'system', systemDark: false, expected: false },
    { saved: 'invalid', systemDark: true, expected: true },
    { saved: 'dark', systemDark: false, expected: true },
    { saved: 'light', systemDark: true, expected: false },
    { saved: null, systemDark: false, expected: false, storageBlocked: true },
  ]

  for (const [index, scenario] of cases.entries()) {
    await t.test(JSON.stringify(scenario), async (caseTest) => {
      const { saved, systemDark, expected, storageBlocked } = scenario
      const media = Object.assign(new EventTarget(), { matches: systemDark })
      const matchMedia = (query) => {
        assert.equal(query, '(prefers-color-scheme: dark)')
        return media
      }
      const window = Object.assign(new EventTarget(), { matchMedia })
      let writes = 0
      let stored = saved
      const localStorage = {
        getItem(key) {
          assert.equal(key, 'dl-admin-theme')
          if (storageBlocked) throw new Error('存储不可用')
          return stored
        },
        setItem(key, value) {
          assert.equal(key, 'dl-admin-theme')
          if (storageBlocked) throw new Error('存储不可用')
          writes++
          stored = value
        },
      }
      let rootIsDark
      const document = {
        documentElement: {
          classList: {
            toggle(className, enabled) {
              assert.equal(className, 'dark')
              rootIsDark = enabled
            },
          },
        },
      }
      caseTest.after(() => {
        const pinia = getActivePinia()
        if (pinia) {
          disposePinia(pinia)
          setActivePinia(undefined)
        }
      })
      for (const [name, value] of Object.entries({ window, localStorage, document })) {
        const original = Object.getOwnPropertyDescriptor(globalThis, name)
        Object.defineProperty(globalThis, name, { configurable: true, value })
        caseTest.after(() => {
          if (original) {
            Object.defineProperty(globalThis, name, original)
          } else {
            delete globalThis[name]
          }
        })
      }

      runInNewContext(bootScript, { localStorage, matchMedia, document })
      assert.equal(rootIsDark, expected)
      const { isDark, toggleTheme } = await import(`../src/utils/theme.js?case=${index}`)
      assert.equal(isDark.value, expected)
      assert.equal(rootIsDark, expected)

      media.matches = !systemDark
      media.dispatchEvent(Object.assign(new Event('change'), { matches: media.matches }))
      const beforeToggle = saved === 'light' || saved === 'dark' ? expected : !expected
      assert.equal(rootIsDark, beforeToggle)

      assert.equal(writes, 0)
      toggleTheme()
      assert.equal(isDark.value, !beforeToggle)
      assert.equal(rootIsDark, !beforeToggle)
      if (!storageBlocked) {
        assert.equal(stored, beforeToggle ? 'light' : 'dark')
        runInNewContext(bootScript, { localStorage, matchMedia, document })
        assert.equal(rootIsDark, !beforeToggle)

        stored = beforeToggle ? 'dark' : 'light'
        window.dispatchEvent(Object.assign(new Event('storage'), { key: 'dl-admin-theme' }))
        assert.equal(rootIsDark, beforeToggle)
        await Promise.resolve()
        assert.equal(writes, 1)

        stored = 'system'
        window.dispatchEvent(Object.assign(new Event('storage'), { key: 'dl-admin-theme' }))
        assert.equal(rootIsDark, media.matches)
      }
    })
  }
})
