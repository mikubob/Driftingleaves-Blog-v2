import axios from 'axios'

/**
 * 只上报 SPA 未知路由；不用业务请求层，避免上报失败再触发错误页或自动重试。
 * @param {string} apiRoot 接口根路径
 * @param {string} site 站点标识
 * @returns {Promise<void>}
 */
export async function reportNotFound(apiRoot, site) {
  try {
    // 使用 Axios 的 fetch 适配器，确保同源上报也不携带会话 Cookie。
    await axios.post(`${apiRoot}/${site}/security/not-found`, null, {
      adapter: 'fetch',
      withCredentials: false,
      timeout: 5000,
    })
  } catch {
    // 上报失败不影响当前错误页，也不再发送新请求。
  }
}
