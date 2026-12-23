/**
 * 并发上传测试
 * 检查各请求只接收自己的进度，成功或失败后均释放监听。
 */
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { registerHooks } from 'node:module'
import { test } from 'node:test'
import { transformSync } from 'esbuild'

// 在 Node 中替换 Expo 模块，只测试实际上传函数的监听生命周期。
const client = new URL('../src/lib/api-client.ts', import.meta.url)
const hooks = registerHooks({
  resolve(specifier, context, nextResolve) {
    if (context.parentURL === client.href && specifier === 'expo') {
      return { url: 'data:text/javascript,export const requireNativeModule = () => globalThis.uploadTestSession', shortCircuit: true }
    }
    if (context.parentURL === client.href && specifier === 'expo-constants') {
      return { url: 'data:text/javascript,export default {}', shortCircuit: true }
    }
    return nextResolve(specifier, context)
  },
  load(url, context, nextLoad) {
    if (url === client.href) {
      const { code } = transformSync(readFileSync(client, 'utf8'), { loader: 'ts', format: 'esm' })
      return { format: 'module', source: code, shortCircuit: true }
    }
    return nextLoad(url, context)
  },
})
const { observeUpload } = await import(client.href)
hooks.deregister()

test('并行上传各自收到进度，成功或失败时均移除监听', async (t) => {
  const listeners = new Set()
  globalThis.uploadTestSession = {
    addListener(name, listener) {
      assert.equal(name, 'onUploadProgress')
      listeners.add(listener)
      return { remove: () => listeners.delete(listener) }
    },
  }
  t.after(() => { delete globalThis.uploadTestSession })

  const first = Promise.withResolvers()
  const second = Promise.withResolvers()
  const firstEvents = []
  const secondEvents = []
  let firstId
  let secondId
  const firstUpload = observeUpload((_, id) => {
    firstId = id
    return first.promise
  }, (percentage) => firstEvents.push(percentage))
  const secondUpload = observeUpload((_, id) => {
    secondId = id
    return second.promise
  }, (percentage) => secondEvents.push(percentage))

  function send(uploadId, percentage) {
    for (const listener of listeners) listener({ uploadId, percentage })
  }
  assert.notEqual(firstId, secondId)
  send(firstId, 30)
  send(secondId, 55)
  send(firstId, 100)
  first.resolve('已确认')
  assert.equal(await firstUpload, '已确认')
  send(firstId, 100)
  assert.deepEqual(firstEvents, [30, 100])
  assert.deepEqual(secondEvents, [55])

  second.reject(new Error('上传失败'))
  await assert.rejects(secondUpload, /上传失败/)
  assert.equal(listeners.size, 0)
})
