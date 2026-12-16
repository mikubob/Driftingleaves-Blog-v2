let onFailure = () => {}

/**
 * 注册请求错误处理，让各端显示异常页；请求仍返回原错误，供调用方清理和提示。
 * @param {Function} [handler] 全局错误处理函数
 * @returns {void}
 */
export function setRequestFailureHandler(handler = () => {}) {
  onFailure = handler
}

/**
 * 报告请求错误，认证限流和局部请求失败由当前界面提示。
 * @param {Error} error 请求异常
 * @param {string} path 接口路径
 * @param {string} method 请求方法
 * @returns {Error} 原始错误
 */
export function reportRequestFailure(error, path, method) {
  const route = path.split('?')[0]
  if (error.status === 429 && route.startsWith('/blog/auth/')) {
    return error
  }
  // 公开留言和回复读取失败时在列表里重试，保留表单和已读内容。
  if (error.code !== 'ACCESS_BLOCKED' && method === 'GET' && route === '/blog/messages') {
    return error
  }
  // 友链申请的查询、提交和删除在友链页内局部反馈，站点封禁仍显示全局错误页。
  if (error.code !== 'ACCESS_BLOCKED' && /^\/blog\/me\/link-application(?:\/[1-9]\d*)?$/.test(route)) {
    return error
  }
  if (error.code === 'ACCESS_BLOCKED' || !/^\/blog\/analytics\/(page-views|online\/tickets)$/.test(route)) {
    onFailure(error)
  }
  return error
}
