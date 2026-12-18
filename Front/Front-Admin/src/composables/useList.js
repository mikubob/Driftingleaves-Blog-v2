import { reactive, ref } from 'vue'
import { useLatestRequest } from './useLatestRequest.js'
import { getPage } from '../utils/request.js'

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
