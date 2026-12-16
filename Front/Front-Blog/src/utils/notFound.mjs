import axios from 'axios'

/** 独立上报实例，使用 fetch 适配器确保同源请求也不携带会话 Cookie。 */
export const notFoundHttp = axios.create({
  adapter: 'fetch',
  withCredentials: false,
  timeout: 5000,
})

/**
 * 只上报 SPA 未知路由；不用业务请求层，避免上报失败再触发错误页或自动重试。
 * @param {string} apiRoot 接口根路径
 * @param {string} site 站点代号
 * @returns {Promise<void>}
 */
export async function reportNotFound(apiRoot, site) {
  try {
    await notFoundHttp.post(`${apiRoot}/${site}/security/not-found`, null)
  } catch {
    // 上报失败不影响当前错误页，也不再发送新请求。
  }
}
