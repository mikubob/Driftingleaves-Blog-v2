import * as authApi from '../api/auth.js'
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import 'element-plus/es/components/message/style/css'

/**
 * 从同源弹窗接收并兑换绑定票据，整个流程固定发起时看到的账号。
 * @param {Function} expectedUserId 读取发起绑定的账号ID
 * @param {Function} onBound 绑定成功回调
 * @returns {Object} 绑定操作与忙碌状态
 */
export function useOAuthBinding(expectedUserId, onBound) {
  const bindingBusy = ref(false)
  const controller = new AbortController()
  const { signal } = controller
  let popup = null
  let popupTimer
  let openerUserId

  /**
   * 清理弹窗定时检查并重置绑定状态。
   * @returns {void}
   */
  function clearPopup() {
    clearInterval(popupTimer)
    popupTimer = undefined
    popup = null
    openerUserId = undefined
    bindingBusy.value = false
  }

  /**
   * 发起指定平台的第三方账号绑定并在弹窗中打开授权页。
   * @param {Object} provider 授权平台
   * @returns {Promise<void>}
   */
  async function bind(provider) {
    if (bindingBusy.value) {
      return
    }
    // 1. 先在点击事件内创建窗口，避免异步授权请求被浏览器拦截弹窗。
    popup = window.open('about:blank', 'drifting-leaves-bind', 'popup,width=640,height=760')
    if (!popup) {
      ElMessage.warning('请允许弹出授权窗口后重试。')
      return
    }
    bindingBusy.value = true
    try {
      // 2. 请求授权地址并校验协议，锁定发起时对应的后台账号。
      openerUserId = expectedUserId()
      const { data } = await authApi.authorize(provider.source, 'BIND', openerUserId, signal)
      if (signal.aborted) {
        return
      }
      const url = new URL(data.authorizationUrl)
      if (!['http:', 'https:'].includes(url.protocol)) {
        throw new Error('授权地址无效。')
      }

      // 3. 跳转授权页并轮询弹窗关闭状态。
      popup.location.replace(url.href)
      popupTimer = setInterval(() => {
        if (!popup || popup.closed) {
          clearPopup()
        }
      }, 1000)
    } catch (failure) {
      popup?.close()
      clearPopup()
      if (!signal.aborted) {
        ElMessage.error(failure.message)
      }
    }
  }

  /**
   * 接收同源授权弹窗回传的票据并完成绑定兑换。
   * @param {MessageEvent} event 授权窗口消息
   * @returns {Promise<void>}
   */
  async function receiveBinding(event) {
    // 1. 校验消息来源、弹窗引用与票据格式，忽略无关消息。
    if (
      event.origin !== location.origin ||
      !popup ||
      event.source !== popup ||
      !bindingBusy.value ||
      event.data?.type !== 'drifting-leaves-oauth' ||
      typeof event.data.ticket !== 'string' ||
      !/^[A-Za-z0-9_-]{43}$/.test(event.data.ticket)
    ) {
      return
    }

    // 2. 关闭弹窗并按原发起账号兑换票据，成功后通知调用方刷新。
    const userId = openerUserId
    popup.close()
    clearPopup()
    bindingBusy.value = true
    try {
      const { data } = await authApi.exchange(event.data.ticket, userId, signal)
      if (signal.aborted) {
        return
      }
      if (data.operation !== 'BIND') {
        throw new Error('授权结果与绑定流程不匹配。')
      }
      await onBound(signal)
    } catch (failure) {
      if (!signal.aborted) {
        ElMessage.error(failure.message)
      }
    } finally {
      bindingBusy.value = false
    }
  }

  onMounted(() => window.addEventListener('message', receiveBinding))
  onBeforeUnmount(() => {
    controller.abort()
    window.removeEventListener('message', receiveBinding)
    popup?.close()
    clearPopup()
  })

  return { bind, bindingBusy }
}
