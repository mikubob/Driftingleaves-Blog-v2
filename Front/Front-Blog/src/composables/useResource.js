import { onScopeDispose, reactive, ref, shallowRef, watch } from 'vue'

/**
 * 页面筛选改变时取消旧读取，保留加载、失败和空结果的区别。
 * @param {import('vue').WatchSource} source 触发读取的条件
 * @param {Function} load 接收取消信号的数据加载函数
 * @returns {object} 响应式数据、错误、加载状态和重载方法
 */
export function useResource(source, load) {
  const data = shallowRef(null)
  const error = ref('')
  const errorStatus = ref(null)
  const loading = ref(false)
  let disposed = false
  let controller

  /**
   * 取消上一次读取，仅允许最新请求更新页面。
   * @returns {Promise<void>}
   */
  async function reload() {
    // 写操作完成时页面可能已离开，此时无需重新取数。
    if (disposed) {
      return
    }
    // 1. 筛选变化时取消旧请求并清空上次结果。
    controller?.abort()
    const current = new AbortController()
    controller = current
    loading.value = true
    error.value = ''
    errorStatus.value = null
    data.value = null
    try {
      // 2. 请求取消后不再写入结果、错误或加载状态。
      const result = await load(current.signal)
      if (!current.signal.aborted) {
        data.value = result
      }
    } catch (failure) {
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
