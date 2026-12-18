import { onScopeDispose } from 'vue'
import { authorizeOAuth, exchangeOAuthTicket } from '../api/auth.js'

/** 登录和绑定共用同源弹窗。关闭窗口或退出页面时取消未完成的授权，票据只兑换一次。 */
export function useOAuthPopup() {
  let active
  function cancel() {
    active?.abort()
  }
  onScopeDispose(cancel)

  /** 必须由用户点击直接触发，避免浏览器拦截弹窗。 */
  async function open(source, operation) {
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
    const current = new AbortController()
    active = current
    const { signal } = current
    const timer = window.setInterval(() => {
      if (popup.closed) {
        current.abort()
      }
    }, 1000)

    try {
      const { data } = await authorizeOAuth(source, operation, signal)
      if (signal.aborted || popup.closed) {
        return
      }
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
      // 回调页交回票据后会自行关闭，此时停止轮询，保留页面卸载的取消信号。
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
