/**
 * 第三方账号弹窗绑定组合式函数模块 - 负责管理后台个人账号的 OAuth 弹窗授权、票据接收与安全兑换流程
 * 整个绑定流程严格锁定发起时刻的后台账号 ID，并校验同源弹窗引用与票据格式，防止跨账号串绑或伪造消息
 */
import * as authApi from '../api/auth.js'
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import 'element-plus/es/components/message/style/css'

/**
 * 提供第三方平台账号绑定操作与状态管理
 * 负责打开独立授权弹窗、监听同源回传的一次性票据并调用兑换接口完成绑定
 *
 * @param {() => string|null|undefined} expectedUserId 读取发起绑定时刻当前后台账号 ID 的函数
 * @param {(signal: AbortSignal) => Promise<void>} onBound 绑定兑换成功后的业务刷新回调
 * @returns {{ bind: (provider: Object) => Promise<void>, bindingBusy: import('vue').Ref<boolean> }} 发起绑定方法与忙碌状态
 */
export function useOAuthBinding(expectedUserId, onBound) {
  /** 是否正处于弹窗授权或票据兑换流程中 */
  const bindingBusy = ref(false)
  const controller = new AbortController()
  const { signal } = controller
  let popup = null
  let popupTimer
  let openerUserId

  /**
   * 清理弹窗关闭轮询定时器并重置当前绑定会话引用
   *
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
   * 发起指定第三方平台的账号绑定流程并在独立弹窗中加载授权页
   *
   * @param {Object} provider 第三方平台配置对象（包含平台标识 source 等）
   * @returns {Promise<void>}
   */
  async function bind(provider) {
    if (bindingBusy.value) {
      return
    }
    // 1. 先在用户点击事件同步上下文中创建空白弹窗，避免异步请求后再调用 window.open 被浏览器拦截
    popup = window.open('about:blank', 'drifting-leaves-bind', 'popup,width=640,height=760')
    if (!popup) {
      ElMessage.warning('请允许弹出授权窗口后重试。')
      return
    }
    bindingBusy.value = true
    try {
      // 2. 锁定发起绑定时的账号 ID，向后端申请授权跳转地址并校验链接协议仅限 HTTP/HTTPS
      openerUserId = expectedUserId()
      const { data } = await authApi.authorize(provider.source, 'BIND', openerUserId, signal)
      if (signal.aborted) {
        return
      }
      const url = new URL(data.authorizationUrl)
      if (!['http:', 'https:'].includes(url.protocol)) {
        throw new Error('授权地址无效。')
      }

      // 3. 将弹窗跳转到第三方授权页，并定时检查用户是否手动关闭了弹窗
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
   * 接收同源授权完成页通过 postMessage 回传的一次性票据并兑换绑定结果
   *
   * @param {MessageEvent} event 浏览器窗口消息事件
   * @returns {Promise<void>}
   */
  async function receiveBinding(event) {
    // 1. 严格校验消息来源、弹窗引用、绑定忙碌态、消息类型与 43 位票据格式，忽略一切无关或非法消息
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

    // 2. 关闭授权弹窗并取出发起账号，调用兑换接口校验操作类型后通知页面刷新绑定列表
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

  // 挂载时监听跨窗口消息，卸载时中止未完成请求并关闭残留弹窗
  onMounted(() => window.addEventListener('message', receiveBinding))
  onBeforeUnmount(() => {
    controller.abort()
    window.removeEventListener('message', receiveBinding)
    popup?.close()
    clearPopup()
  })

  return { bind, bindingBusy }
}
