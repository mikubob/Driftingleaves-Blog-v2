/**
 * 第三方授权弹窗组合式模块 - 封装同源弹窗打开、授权回调票据监听与一次性换票流程
 * 供第三方登录页与个人中心账号绑定复用，在弹窗关闭或页面卸载时自动中止未完成的授权流程。
 */
import { onScopeDispose } from 'vue'
import { authorizeOAuth, exchangeOAuthTicket } from '../api/auth.js'

/**
 * 创建第三方 OAuth 授权弹窗控制器
 * 登录与账号绑定共用同源弹窗机制；退出页面或手动关闭弹窗时自动取消请求，一次性票据仅兑换一次。
 *
 * @returns {{ open: Function, cancel: Function }} 启动授权弹窗与取消当前授权的方法
 */
export function useOAuthPopup() {
  let active

  /**
   * 取消当前进行中的授权流程并触发相关请求与事件监听清理
   *
   * @returns {void}
   */
  function cancel() {
    active?.abort()
  }
  onScopeDispose(cancel)

  /**
   * 打开第三方平台授权弹窗并等待一次性票据兑换完成
   * 必须由用户点击事件同步触发调用，否则空白弹窗可能被浏览器拦截。
   *
   * @param {string} source 第三方平台标识
   * @param {string} operation 授权操作类型（LOGIN 或 BIND）
   * @returns {Promise<object|undefined>} 授权成功时返回兑换后的业务数据，中途取消返回 undefined
   */
  async function open(source, operation) {
    // 1. 先取消上一次未结束的授权，并在用户点击同步栈内预先打开空白弹窗防拦截
    cancel()
    const login = operation === 'LOGIN'
    const popup = window.open(
      'about:blank',
      login ? 'dl-blog-login' : 'dl-blog-bind',
      login ? 'width=560,height=720' : 'popup,width=640,height=760'
    )
    if (!popup) {
      throw new Error('请允许本站弹窗后重试。')
    }
    // 2. 创建本次授权专用的取消控制器，并轮询检测用户是否手动关闭了弹窗
    const current = new AbortController()
    active = current
    const { signal } = current
    const timer = window.setInterval(() => {
      if (popup.closed) {
        current.abort()
      }
    }, 1000)

    try {
      // 3. 向服务端申请第三方授权跳转地址，若期间已中止则直接退出
      const { data } = await authorizeOAuth(source, operation, signal)
      if (signal.aborted || popup.closed) {
        return
      }
      // 4. 监听同源且来自当前弹窗的 postMessage 回调消息，再将弹窗重定向到授权页
      const ticket = await new Promise((resolve) => {
        signal.addEventListener('abort', () => resolve(null), { once: true })
        window.addEventListener('message', (event) => {
          if (event.origin !== window.location.origin || event.source !== popup
            || event.data?.type !== 'dl-blog-oauth-login') {
            return
          }
          const value = event.data.ticket
          if (typeof value === 'string' && value && value.length <= 512) {
            resolve(value)
          }
        }, { signal })
        popup.location.replace(data.authorizationUrl)
      })
      if (!ticket || signal.aborted) {
        return
      }
      // 5. 拿到票据后立即关闭弹窗与轮询（仍保留页面卸载的取消信号），再向后端兑换最终结果
      window.clearInterval(timer)
      popup.close()
      const result = await exchangeOAuthTicket(ticket, signal)
      signal.throwIfAborted()
      if (result.data.operation !== operation) {
        throw new Error('授权流程不匹配，请重新发起授权。')
      }
      return result.data
    } catch (failure) {
      if (!signal.aborted) {
        throw failure
      }
    } finally {
      // 6. 统一收尾：中止控制器、清除定时器并确保弹窗关闭
      current.abort()
      window.clearInterval(timer)
      popup.close()
      if (active === current) {
        active = null
      }
    }
  }

  return { open, cancel }
}
