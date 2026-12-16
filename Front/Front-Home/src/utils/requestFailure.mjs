let onFailure = () => {}

/**
 * 注册主页请求失败回调，卸载时不传参数即可解除。
 * @param {(error: Error) => void} [handler] 页面错误处理函数
 * @returns {void}
 */
export function setRequestFailureHandler(handler = () => {}) {
  onFailure = handler
}

/**
 * 通知主页显示错误页，普通统计错误仅交给调用方处理。
 * @param {Error & {code?: string}} error 请求错误
 * @param {string} path 请求路径
 * @returns {Error} 原始错误
 */
export function reportRequestFailure(error, path) {
  const route = path.split('?')[0]
  if (
    error.code === 'ACCESS_BLOCKED' ||
    !/^\/home\/analytics\/(page-views|online\/tickets)$/.test(route)
  ) {
    onFailure(error)
  }
  return error
}
