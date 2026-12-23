/**
 * 邮箱验证码倒计时组合式函数模块 - 统一管理后台发码按钮的冷却读秒与跨标签页同步
 * 通过本地存储记录下一次可重发时间戳，在页面刷新或同源多标签页切换时保持一致的限流倒计时
 */
import { onMounted, onUnmounted, ref, watch } from 'vue'

/**
 * 浏览器本地存储中保存可重发时间戳的键名
 */
const storageKey = 'dl-email-code-resend-at'

/**
 * 全站共享的下一次允许重发验证码的时间戳（毫秒）
 */
const resendAt = ref(0)

/**
 * 从浏览器本地存储读取已保存的可重发时间戳
 * 刷新页面后可依据该时间戳恢复剩余读秒；浏览器禁用存储时安全回退为 0
 *
 * @returns {number} 可重发时间戳（毫秒），读取失败或无记录时返回 0
 */
function readResendAt() {
  try {
    return Number(localStorage.getItem(storageKey)) || 0
  } catch {
    return 0
  }
}

/**
 * 提供邮箱验证码重发冷却状态与启动方法
 * 同一站点下的全部发码入口共享截止时间；当本地存储不可用时仅在当前页面内维持倒计时
 *
 * @returns {{ secondsLeft: import('vue').Ref<number>, startCooldown: (seconds?: number) => void }} 剩余冷却秒数和启动冷却方法
 */
export function useEmailCodeCooldown() {
  /** 当前展示给按钮的剩余等待秒数 */
  const secondsLeft = ref(0)
  let timer

  /**
   * 按绝对截止时间重新计算剩余秒数，并调度下一次整秒刷新
   *
   * @returns {void}
   */
  function updateSeconds() {
    // 1. 先清除旧定时器，计算距离截止时间的真实毫秒差
    clearTimeout(timer)
    const remaining = resendAt.value - Date.now()
    secondsLeft.value = Math.max(0, Math.ceil(remaining / 1000))
    // 2. 尚未到期时对齐到下一整秒边界触发刷新，避免页面后台休眠引起累计漂移
    if (remaining > 0) {
      timer = setTimeout(updateSeconds, remaining % 1000 || 1000)
    }
  }

  /**
   * 响应其他同源标签页写入本地存储的重发时间，取较晚者延长倒计时
   *
   * @param {StorageEvent} event 浏览器跨标签页存储变更事件
   * @returns {void}
   */
  function syncResendAt(event) {
    if (event.key === storageKey || event.key === null) {
      resendAt.value = Math.max(resendAt.value, readResendAt())
    }
  }

  // 1. 初始化时同步本地存储中的截止时间，并监听截止时间变化立即刷新倒计时
  resendAt.value = Math.max(resendAt.value, readResendAt())
  watch(resendAt, updateSeconds, { immediate: true, flush: 'sync' })

  // 2. 挂载后监听跨标签页存储事件，组件卸载时及时清理定时器与事件监听
  onMounted(() => window.addEventListener('storage', syncResendAt))
  onUnmounted(() => {
    clearTimeout(timer)
    window.removeEventListener('storage', syncResendAt)
  })

  /**
   * 开启或延长验证码发送冷却时间
   * 已处于冷却中时只能取更晚的截止时间，防止较短倒计时覆盖较长的限流等待
   *
   * @param {number} [seconds=60] 本次冷却秒数，默认 60 秒
   * @returns {void}
   */
  function startCooldown(seconds = 60) {
    // 1. 综合当前内存值、本地存储值与本次冷却时长，取最大截止时间戳
    resendAt.value = Math.max(resendAt.value, readResendAt(), Date.now() + seconds * 1000)
    // 2. 尝试持久化到本地存储以同步其他标签页，存储被禁用时静默保留本页倒计时
    try {
      localStorage.setItem(storageKey, String(resendAt.value))
    } catch {
      // 无法写入浏览器存储时，本页倒计时继续。
    }
  }

  return { secondsLeft, startCooldown }
}
