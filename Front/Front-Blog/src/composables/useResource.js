/**
 * 异步资源加载组合式模块 - 提供响应式数据请求、条件变化自动取消旧请求与状态隔离
 * 保证快速切换筛选条件或路由时仅由最新请求更新视图，清晰区分加载中、失败与空数据状态。
 */
import { onScopeDispose, reactive, ref, shallowRef, watch } from 'vue'

/**
 * 监听依赖条件自动加载异步资源，并在条件变更或组件销毁时取消未完成的旧请求
 *
 * @param {import('vue').WatchSource} source 触发重新读取的响应式条件
 * @param {Function} load 接收 AbortSignal 并返回数据 Promise 的加载函数
 * @returns {object} 包含响应式 data、error、errorStatus、loading 与 reload 方法的状态对象
 */
export function useResource(source, load) {
  const data = shallowRef(null)
  const error = ref('')
  const errorStatus = ref(null)
  const loading = ref(false)
  let disposed = false
  let controller

  /**
   * 主动重新加载资源
   * 会先取消上一次未完成的读取，仅允许本次最新请求在未中止的情况下写入状态。
   *
   * @returns {Promise<void>} 本次加载流程结束后完成
   */
  async function reload() {
    // 1. 组件作用域已销毁时直接跳过（避免写操作回调触发无意义的重新取数）
    if (disposed) {
      return
    }
    // 2. 取消上一轮未完成请求，并重置加载态、错误信息与旧数据
    controller?.abort()
    const current = new AbortController()
    controller = current
    loading.value = true
    error.value = ''
    errorStatus.value = null
    data.value = null
    try {
      // 3. 发起最新请求，仅在未被后续请求取消时写入返回数据
      const result = await load(current.signal)
      if (!current.signal.aborted) {
        data.value = result
      }
    } catch (failure) {
      // 4. 捕获真实失败并记录文案与 HTTP 状态码，忽略已取消请求的异常
      if (!current.signal.aborted) {
        error.value = failure?.message || '加载失败，请重试。'
        errorStatus.value = failure?.status ?? null
      }
    } finally {
      if (!current.signal.aborted) {
        loading.value = false
      }
    }
  }

  watch(source, reload, { immediate: true })
  onScopeDispose(() => {
    disposed = true
    controller?.abort()
  })
  return reactive({ data, error, errorStatus, loading, reload })
}
