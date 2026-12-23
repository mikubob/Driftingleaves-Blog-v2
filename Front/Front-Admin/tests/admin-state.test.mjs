/**
 * 管理列表状态测试
 * 验证切换记录、取消请求和加载失败后页面保留的筛选条件与数据。
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { effectScope } from 'vue'
import { useLatestRequest, useList } from '../src/composables/useList.js'
import { useFormError, profileChanges, validatePassword } from '../src/utils/form.js'
import { interpolateCount } from '../src/utils/format.js'
import { allowedPages } from '../src/router/navigation.js'
import { http } from '../src/utils/request.js'
import { installAdminMotion } from '../src/utils/motion.js'
import { syncSession } from '../src/stores/session.js'

test('切换记录后忽略迟到的成功、失败和加载结束，卸载后不再发起请求', async (t) => {
  const scope = effectScope()
  t.after(() => scope.stop())
  const result = []
  const request = scope.run(() => useLatestRequest())
  const first = Promise.withResolvers()
  const second = Promise.withResolvers()
  const last = Promise.withResolvers()
  const apply = (value) => result.push(value)
  let signal
  const a = request.run((current) => {
    signal = current
    return first.promise
  }, apply)
  const b = request.run(() => second.promise, apply)
  assert.ok(signal.aborted)
  const c = request.run(() => last.promise, apply)
  second.reject(new Error('旧请求失败'))
  await b
  assert.equal(request.loading.value, true)
  assert.equal(request.error.value, '')
  last.resolve('新记录')
  await c
  first.resolve('旧记录')
  await a
  assert.deepEqual(result, ['新记录'])
  assert.equal(request.loading.value, false)

  const pending = request.run(async () => '取消', apply)
  request.cancel()
  await pending
  const disposed = request.run(async () => '卸载', apply)
  scope.stop()
  await disposed
  await request.run(() => assert.fail('卸载后发起了请求'), apply)
  assert.deepEqual(result, ['新记录'])
  assert.equal(request.error.value, '')
})

test('上游抛出的 AbortError 不写入错误状态也不触发错误回调', async (t) => {
  const scope = effectScope()
  t.after(() => scope.stop())
  const errors = []
  const request = scope.run(() => useLatestRequest((failure) => errors.push(failure)))
  const abortError = new Error('已取消')
  abortError.name = 'AbortError'
  await request.run(() => Promise.reject(abortError), () => assert.fail('不应回填'))
  assert.equal(request.error.value, '')
  assert.equal(request.loading.value, false)
  assert.deepEqual(errors, [])
})

test('列表保留字符串筛选和计数，失败保留错误，空页和非法分页分别处理', async (t) => {
  const adapter = http.defaults.adapter
  const scope = effectScope()
  t.after(() => {
    scope.stop()
    http.defaults.adapter = adapter
  })
  const id = '9223372036854775807'
  const list = scope.run(() => useList('/admin/users', { roleId: id, status: 0 }))
  let data = { records: [{ userId: id }], page: 1, pageSize: 10, total: id, totalPages: '2' }
  let status = 200
  let url
  http.defaults.adapter = async (config) => {
    url = config.url
    return {
      config, status, headers: {},
      data: { code: status === 200 ? 'OK' : 'FORBIDDEN', msg: '没有权限', data, errors: [] }
    }
  }
  await list.load()
  assert.equal(url, '/admin/users?roleId=9223372036854775807&status=0&page=1&pageSize=10')
  assert.equal(list.total.value, id)
  assert.equal(list.rows.value[0].userId, id)
  status = 403
  await list.changePage(2)
  assert.equal(list.error.value, '没有权限')
  assert.equal(list.rows.value[0].userId, id)
  status = 200
  data = { ...data, total: 0 }
  await list.load()
  assert.match(list.error.value, /列表数据/)
  data = { records: [], page: 1, pageSize: 20, total: '0', totalPages: '0' }
  await list.changePageSize(20)
  assert.equal(list.error.value, '')
  assert.deepEqual(list.rows.value, [])
  assert.equal(list.page.value, 1)
  assert.equal(list.pageSize.value, 20)
})

test('PATCH 仅包含变更项，清空传 null，换邮箱携带前导零验证码', () => {
  const current = { nickname: '用户', avatar: 'https://example.test/a', intro: null, email: 'a@example.test' }
  const form = { ...current, intro: '', emailCode: '001234', status: 1, userId: '2', createTime: 'ignored' }
  assert.deepEqual(profileChanges(form, current), {})
  form.avatar = ' '
  assert.deepEqual(profileChanges(form, current), { avatar: null })
  form.email = 'A@example.test'
  assert.deepEqual(profileChanges(form, current), { avatar: null, email: form.email })
  form.email = 'new@example.test'
  assert.deepEqual(profileChanges(form, current), { avatar: null, email: form.email, emailCode: '001234' })
  assert.equal(validatePassword(' 123456 '), true)
  assert.equal(validatePassword('中'.repeat(25)), false)
})

test('字段错误保留在表单，去除重复提示', () => {
  const { formError, reportFormError } = useFormError()
  const item = { field: 'nickname', message: '请输入昵称' }
  reportFormError({ errors: [item, item, { field: 'email', message: '邮箱无效' }] })
  assert.equal(formError.value, '请输入昵称 邮箱无效')
})

test('计数滚动跨过安全整数仍保留十进制精度', () => {
  const end = '9223372036854775807'
  assert.equal(interpolateCount('0', end, 1), end)
  assert.equal(interpolateCount(end, '9223372036854775805', 0.5), '9223372036854775806')
  assert.equal(interpolateCount('0', '1', 0.5), '1')
})

test('菜单必须命中自有组件白名单和权限范围', () => {
  const menu = { menuType: 'M', status: 1, path: '/logs', component: 'system/log/index' }
  const capabilities = { permissionCodes: ['sys:log:query'], dataScopes: { 'sys:log:query': 'SELF' } }
  assert.deepEqual(allowedPages([menu], capabilities), [])
  capabilities.dataScopes['sys:log:query'] = 'ALL'
  const menus = [menu, { ...menu, path: '//other' }, { ...menu, component: 'constructor' }]
  assert.deepEqual(allowedPages(menus, capabilities), [menu])
})

test('卸载动效移除全局与按钮监听，跨页通道可关闭', (t) => {
  const events = []
  globalThis.window = Object.assign(new EventTarget(), {
    BroadcastChannel: class {
      postMessage(value) {
        events.push(value)
      }
      close() {
        events.push('closed')
      }
    },
    getComputedStyle: () => ({ position: 'relative' })
  })
  globalThis.document = new EventTarget()
  t.after(() => {
    delete globalThis.window
    delete globalThis.document
  })
  const channel = syncSession('admin', () => {})
  channel.notify()
  channel.close()
  assert.deepEqual(events, [null, 'closed'])
  const classes = new Set()
  const target = Object.assign(new EventTarget(), {
    classList: {
      contains: (key) => classes.has(key),
      add: (key) => classes.add(key),
      remove: (key) => classes.delete(key)
    },
    getBoundingClientRect: () => ({ width: 0, height: 0 })
  })
  document.closest = () => target
  const remove = installAdminMotion()
  document.dispatchEvent(new Event('pointerdown'))
  assert.ok(classes.has('is-pressing'))
  remove()
  document.dispatchEvent(new Event('pointerdown'))
  assert.equal(classes.size, 0)
})
