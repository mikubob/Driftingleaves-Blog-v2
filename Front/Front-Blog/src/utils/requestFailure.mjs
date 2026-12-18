const localReads = new Set([
  '/blog/messages', '/blog/profile', '/blog/statistics', '/blog/configs', '/blog/music',
  '/blog/categories', '/blog/tags', '/blog/social-links', '/blog/me', '/blog/me/comments',
  '/blog/me/messages', '/blog/me/liked-articles', '/blog/me/rss-subscription',
  '/blog/me/oauth-bindings', '/blog/me/capabilities', '/blog/auth/captcha',
  '/blog/auth/math-captcha', '/blog/auth/oauth/providers',
])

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
  // 可独立重试的区块在原位置报错，保留编辑内容和其他已成功加载的区块。
  const localRead = localReads.has(route) || /^\/blog\/articles\/[1-9]\d*\/comments$/.test(route)
  if (error.code !== 'ACCESS_BLOCKED' && method === 'GET' && localRead) {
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
