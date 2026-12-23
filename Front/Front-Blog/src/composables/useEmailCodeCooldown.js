/**
 * 邮箱验证码冷却组合式模块 - 维护全站共享的发码倒计时并在多标签页间同步状态
 * 通过 localStorage 持久化允许重发的时间戳，确保刷新页面或跨标签页打开时倒计时连续准确。
 */
import { onMounted, onUnmounted, ref, watch } from 'vue'

/**
 * 浏览器本地存储中保存允许重发时间戳的键名
 */
const storageKey = 'dl-email-code-resend-at'

/**
 * 全局共享的允许重发毫秒时间戳，供同页多个发码入口复用
 */
const resendAt = ref(0)

/**
 * 从浏览器本地存储读取已保存的重发时间戳
 * 刷新页面后可据此继续读秒；若浏览器禁用存储则安全降级返回 0。
 *
 * @returns {number} 允许重发的毫秒时间戳
 */
function readResendAt() {
  try {
    return Number(localStorage.getItem(storageKey)) || 0
  } catch {
    return 0
  }
}

/**
 * 订阅并控制全站共享的邮箱验证码重发冷却倒计时
 * 同一站点下的各发码入口共用重发时间；本地存储不可用时仍保留当前页面内的倒计时。
 *
 * @returns {{ secondsLeft: import('vue').Ref<number>, startCooldown: Function }} 剩余冷却秒数与启动冷却方法
 */
export function useEmailCodeCooldown() {
  const secondsLeft = ref(0)
  let timer

  /**
   * 重新计算剩余秒数，并按下一整秒边界调度下一次刷新
   *
   * @returns {void}
   */
  function updateSeconds() {
    clearTimeout(timer)
    const remaining = resendAt.value - Date.now()
    secondsLeft.value = Math.max(0, Math.ceil(remaining / 1000))
    if (remaining > 0) {
      timer = setTimeout(updateSeconds, remaining % 1000 || 1000)
    }
  }

  /**
   * 响应其他标签页对本地存储的更新，保持较长的冷却截止时间
   *
   * @param {StorageEvent} event 浏览器 storage 事件对象
   * @returns {void}
   */
  function syncResendAt(event) {
    if (event.key === storageKey || event.key === null) {
      resendAt.value = Math.max(resendAt.value, readResendAt())
    }
  }

  // 1. 初始化时与本地存储对齐较晚的重发时间，并同步启动倒计时监听
  resendAt.value = Math.max(resendAt.value, readResendAt())
  watch(resendAt, updateSeconds, { immediate: true, flush: 'sync' })
  // 2. 挂载期间监听跨标签页 storage 同步，卸载时清理定时器与监听
  onMounted(() => window.addEventListener('storage', syncResendAt))
  onUnmounted(() => {
    clearTimeout(timer)
    window.removeEventListener('storage', syncResendAt)
  })

  /**
   * 启动或延长验证码重发冷却期并同步写入本地存储
   * 已处于冷却中时只允许延长，不会缩短既有的剩余等待时间。
   *
   * @param {number} [seconds=60] 需要等待的冷却秒数
   * @returns {void}
   */
  function startCooldown(seconds = 60) {
    // 1. 取当前内存值、本地存储值与新截止时间三者中的最大值
    resendAt.value = Math.max(resendAt.value, readResendAt(), Date.now() + seconds * 1000)
    // 2. 尝试持久化到本地存储，供刷新及其他标签页读取
    try {
      localStorage.setItem(storageKey, String(resendAt.value))
    } catch {
      // 无法写入浏览器存储时，仅保留当前页面内的倒计时。
    }
  }

  return { secondsLeft, startCooldown }
}
