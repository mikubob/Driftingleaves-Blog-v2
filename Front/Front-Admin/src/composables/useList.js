/**
 * 列表分页与竞态请求组合式函数模块 - 提供后台管理列表的统一分页、防过期覆盖与弹窗请求取消能力
 * 包含竞态保护封装 useLatestRequest、弹窗详情请求封装 useDialogRequest 与通用分页列表封装 useList
 */
import { onDeactivated, onScopeDispose, reactive, ref } from 'vue'
import { getPage } from '../utils/request.js'

/**
 * 创建带竞态取消保护的异步请求控制器
 * 连续发起查询时自动中止前一次未完成请求，保证过期响应不能覆盖最新数据、错误提示或加载状态
 *
 * @param {Function} [onError] 发生非取消异常时的附加错误回调（例如弹窗尚未展示时用消息条提示）
 * @returns {{ run: Function, cancel: Function, loading: import('vue').Ref<boolean>, error: import('vue').Ref<string> }} 请求执行器、取消方法及响应式状态
 */
export function useLatestRequest(onError) {
  /** 是否存在正在进行中的最新请求 */
  const loading = ref(false)
  /** 最近一次失败请求的错误文案 */
  const error = ref('')
  let controller
  let disposed = false

  /**
   * 主动中止当前在途请求并复位加载状态
   *
   * @returns {void}
   */
  function cancel() {
    controller?.abort()
    loading.value = false
  }

  // 组件或响应式作用域销毁时自动中止请求，并阻止后续继续发起新请求
  onScopeDispose(() => {
    disposed = true
    cancel()
  })

  /**
   * 发起一次受竞态保护的异步加载并在结果有效时回填
   *
   * @param {(signal: AbortSignal) => Promise<any>} fetchData 接收取消信号并返回 Promise 的取数函数
   * @param {(result: any) => void} apply 请求成功且未被新请求替代时的结果应用回调
   * @returns {Promise<void>}
   */
  async function run(fetchData, apply) {
    // 1. 作用域已销毁时直接忽略，防止卸载后的异步回调再次触发请求
    if (disposed) {
      return
    }
    // 2. 中止上一轮在途请求，为本次请求创建独立 AbortController 并清空历史错误
    controller?.abort()
    const current = new AbortController()
    controller = current
    loading.value = true
    error.value = ''
    try {
      // 3. 执行取数逻辑，仅在当前请求未被取消时应用返回结果
      const result = await fetchData(current.signal)
      if (!current.signal.aborted) {
        apply(result)
      }
    } catch (failure) {
      // 4. 忽略主动取消与上游 AbortError，其余异常记录错误并通知调用方
      if (!current.signal.aborted && failure?.name !== 'AbortError') {
        error.value = failure.message
        onError?.(failure)
      }
    } finally {
      // 5. 仅当本次请求仍是最新请求时关闭 loading，避免旧请求提前结束加载态
      if (controller === current) {
        loading.value = false
      }
    }
  }

  return { run, cancel, loading, error }
}

/**
 * 为详情或编辑弹窗创建自动取消的请求控制器
 * 失败时自动通过全局消息提示原因，且在 keep-alive 页面失活时中止在途请求，避免返回页面后突然弹出旧详情
 *
 * @returns {{ run: Function, cancel: Function, loading: import('vue').Ref<boolean>, error: import('vue').Ref<string> }} 弹窗专用请求控制器
 */
export function useDialogRequest() {
  const request = useLatestRequest((failure) => ElMessage.error(failure.message))
  onDeactivated(request.cancel)
  return request
}

/**
 * 管理端通用分页列表状态封装
 * 统一托管筛选条件、分页页码、大整数字符串总数及竞态请求取消，各业务页面只需关注具体筛选项与操作列
 *
 * @param {string} path 列表分页接口路径
 * @param {Object} initialFilters 列表初始筛选条件对象
 * @returns {Object} 筛选对象、列表数据、分页状态及加载/翻页/重置方法
 */
export function useList(path, initialFilters) {
  /** 当前列表筛选条件 */
  const filters = reactive({ ...initialFilters })
  /** 当前页记录数组 */
  const rows = ref([])
  /** 当前页码（从 1 开始） */
  const page = ref(1)
  /** 每页显示条数 */
  const pageSize = ref(10)
  /** 总记录数（保留十进制字符串以防 BIGINT 精度丢失） */
  const total = ref('0')
  /** 总页数（保留十进制字符串） */
  const totalPages = ref('0')
  const { run, loading, error } = useLatestRequest()

  /**
   * 按当前筛选条件和分页参数加载列表数据
   *
   * @param {boolean} [reset=false] 为 true 时先将页码重置为第 1 页再查询
   * @returns {Promise<void>}
   */
  function load(reset = false) {
    // 1. 按查询需要重置页码并组装完整分页筛选参数
    if (reset) {
      page.value = 1
    }
    const params = { ...filters, page: page.value, pageSize: pageSize.value }
    // 2. 通过竞态请求控制器发起分页查询，仅应用最新一次响应结果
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
   * 切换到指定页码并重新拉取列表
   *
   * @param {number} value 目标页码
   * @returns {Promise<void>}
   */
  function changePage(value) {
    page.value = value
    return load()
  }

  /**
   * 更新每页条数并自动回到第 1 页重新查询
   *
   * @param {number} value 新的每页条数
   * @returns {Promise<void>}
   */
  function changePageSize(value) {
    pageSize.value = value
    return load(true)
  }

  /**
   * 恢复初始筛选条件并回到第 1 页重新查询
   *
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
