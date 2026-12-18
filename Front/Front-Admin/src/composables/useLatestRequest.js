import { onDeactivated, onScopeDispose, ref } from 'vue'

/**
 * 同一查询只接收最后一次结果，过期请求不能覆盖数据、错误或加载状态。
 * @param {Function} [onError] 弹窗尚未打开时由调用方提示错误
 * @returns {Object} 查询、取消方法和当前加载状态
 */
export function useLatestRequest(onError) {
  const loading = ref(false)
  const error = ref('')
  let controller
  let disposed = false

  function cancel() {
    controller?.abort()
    loading.value = false
  }

  onScopeDispose(() => {
    disposed = true
    cancel()
  })

  async function run(fetchData, apply) {
    if (disposed) {
      return
    }
    controller?.abort()
    const current = new AbortController()
    controller = current
    loading.value = true
    error.value = ''
    try {
      const result = await fetchData(current.signal)
      if (!current.signal.aborted) {
        apply(result)
      }
    } catch (failure) {
      if (!current.signal.aborted) {
        error.value = failure.message
        onError?.(failure)
      }
    } finally {
      if (controller === current) {
        loading.value = false
      }
    }
  }

  return { run, cancel, loading, error }
}

/** 缓存页面离开时取消弹窗请求，返回页面后不再弹出上次的详情。 */
export function useDialogRequest() {
  const request = useLatestRequest((failure) => ElMessage.error(failure.message))
  onDeactivated(request.cancel)
  return request
}
