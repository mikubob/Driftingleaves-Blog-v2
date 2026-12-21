import { onDeactivated, onScopeDispose, reactive, ref } from 'vue'
import { getPage } from '../utils/request.js'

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
      if (!current.signal.aborted && failure?.name !== 'AbortError') {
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

/**
 * 管理列表共用分页和请求取消，业务筛选与操作留在各页面。
 * @param {string} path 请求路径
 * @param {Object} initialFilters 初始筛选条件
 * @returns {Object} 分页状态、筛选条件及加载方法
 */
export function useList(path, initialFilters) {
  const filters = reactive({ ...initialFilters })
  const rows = ref([])
  const page = ref(1)
  const pageSize = ref(10)
  const total = ref('0')
  const totalPages = ref('0')
  const { run, loading, error } = useLatestRequest()

  /**
   * 按当前筛选条件和页码加载列表。
   * @param {boolean} [reset] 是否回到第一页
   * @returns {Promise<void>}
   */
  function load(reset = false) {
    // 1. 按查询需要重置页码并取消旧请求。
    if (reset) {
      page.value = 1
    }
    const params = { ...filters, page: page.value, pageSize: pageSize.value }
    return run(
      (signal) => getPage(path, params, signal),
      (data) => {
        rows.value = data.records
        total.value = data.total
        totalPages.value = data.totalPages
      }
    )
  }

  /**
   * 跳到指定页并重新查询。
   * @param {number} value 目标页码
   * @returns {Promise<void>}
   */
  function changePage(value) {
    page.value = value
    return load()
  }

  /**
   * 更新每页条数并从首页查询。
   * @param {number} value 每页条数
   * @returns {Promise<void>}
   */
  function changePageSize(value) {
    pageSize.value = value
    return load(true)
  }

  /**
   * 恢复初始筛选并查询。
   * @returns {Promise<void>}
   */
  function reset() {
    Object.assign(filters, initialFilters)
    return load(true)
  }

  return {
    filters, rows, page, pageSize, total, totalPages,
    loading, error, load, reset, changePage, changePageSize,
  }
}
