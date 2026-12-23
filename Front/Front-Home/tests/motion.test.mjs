/**
 * 交互动效测试
 * 检查重复安装、松手和卸载后剩余的指针监听。
 */
import assert from 'node:assert/strict'
import { getEventListeners } from 'node:events'
import { test } from 'node:test'
import { installHomeMotion } from '../src/utils/motion.js'

test('重复安装只绑定一次，松手和卸载都会移除指针离开监听', (t) => {
  const button = new EventTarget()
  const classes = new Set()
  button.classList = {
    add: (...names) => names.forEach((name) => classes.add(name)),
    remove: (name) => classes.delete(name),
    contains: (name) => classes.has(name)
  }
  button.getBoundingClientRect = () => ({ width: 0, height: 0 })
  globalThis.document = Object.assign(new EventTarget(), { closest: () => button })
  globalThis.window = new EventTarget()
  const stop = installHomeMotion()
  t.after(() => {
    stop()
    delete globalThis.document
    delete globalThis.window
  })

  assert.equal(installHomeMotion(), stop)
  document.dispatchEvent(new Event('pointerdown'))
  assert.equal(classes.has('is-pressing'), true)
  assert.equal(getEventListeners(button, 'pointerleave').length, 1)
  document.dispatchEvent(new Event('pointerup'))
  assert.equal(getEventListeners(button, 'pointerleave').length, 0)
  assert.equal(classes.has('is-rebounding'), true)

  document.dispatchEvent(new Event('pointerdown'))
  stop()
  assert.equal(classes.has('is-pressing'), false)
  assert.equal(getEventListeners(button, 'pointerleave').length, 0)
  for (const event of ['pointerdown', 'pointerup', 'pointercancel', 'animationend']) {
    assert.equal(getEventListeners(document, event).length, 0)
  }
  assert.equal(getEventListeners(window, 'blur').length, 0)
  const stopAgain = installHomeMotion()
  assert.equal(getEventListeners(document, 'pointerdown').length, 1)
  stopAgain()
})
