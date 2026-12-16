import { onScopeDispose, reactive, ref } from 'vue'
import { getPage } from '../utils/request.js'

/**
 * 管理列表共用分页和请求取消，业务筛选与操作留在各页面。
 * @param {string} path 请求路径
 * @param {Object} [initialFilters] 初始筛选条件
 * @param {number} [initialPageSize] 每页初始条数
 * @returns {Object} 分页状态、筛选条件及加载方法
 */
export function useList(path, initialFilters = {}, initialPageSize = 10) {
  const filters = reactive({ ...initialFilters })
  const rows = ref([])
  const page = ref(1)
  const pageSize = ref(initialPageSize)
  const total = ref('0')
  const totalPages = ref('0')
  const loading = ref(false)
  const error = ref('')
  let controller

  /**
   * 按当前筛选条件和页码加载列表。
   * @param {boolean} [reset] 是否回到第一页
   * @returns {Promise<void>}
   */
  async function load(reset = false) {
    // 1. 按查询需要重置页码并取消旧请求。
    if (reset) {
      page.value = 1
    }
    controller?.abort()
    const current = new AbortController()
    controller = current
    loading.value = true
    error.value = ''
    try {
      // 2. 用同一次分页响应更新记录和总数。
      const data = await getPage(
        path,
        { ...filters, page: page.value, pageSize: pageSize.value },
        current.signal,
      )
      rows.value = data.records
      total.value = data.total
      totalPages.value = data.totalPages
    } catch (failure) {
      if (failure.name !== 'AbortError') {
        error.value = failure.message
      }
    } finally {
      // 3. 只有当前请求可以结束加载状态。
      if (controller === current) {
        loading.value = false
      }
    }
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

  onScopeDispose(() => controller?.abort())
  return {
    filters, rows, page, pageSize, total, totalPages,
    loading, error, load, reset, changePage, changePageSize,
  }
}
