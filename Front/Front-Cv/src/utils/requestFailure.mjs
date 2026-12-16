let onFailure = () => {}

/**
 * 注册异常页处理函数，卸载时省略参数即可清除。
 * @param {(error: Error) => void} [handler] 页面错误处理函数
 * @returns {void}
 */
export function setRequestFailureHandler(handler = () => {}) {
  onFailure = handler
}

/**
 * 通知异常页，普通统计失败跳过通知，访问被封禁时仍通知。
 * @param {Error & {code?: string}} error 请求错误
 * @param {string} path 相对接口路径
 * @returns {Error} 供调用方继续抛出的原错误
 */
export function reportRequestFailure(error, path) {
  const route = path.split('?')[0]
  if (
    error.code === 'ACCESS_BLOCKED' ||
    !/^\/cv\/analytics\/(page-views|online\/tickets)$/.test(route)
  ) {
    onFailure(error)
  }
  return error
}
