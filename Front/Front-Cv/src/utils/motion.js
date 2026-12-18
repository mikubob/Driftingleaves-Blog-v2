/**
 * 简历端交互动效：按压回弹（96% -> 103% -> 100%）与波纹跟手。
 */

const INTERACTIVE_SELECTOR =
  '.bar-button, .contact-list li:has(a), .section-nav a, .error-message button, .batch-button'
let uninstall

/**
 * 在按下位置生成扩散波纹。
 * @param {HTMLElement} target 交互元素
 * @param {PointerEvent} event 指针按下事件
 * @returns {void}
 */
function spawnRipple(target, event) {
  // 1. 将指针位置换算为元素内坐标，没有可见尺寸时跳过。
  const rect = target.getBoundingClientRect()
  if (!rect.width || !rect.height) {
    return
  }

  const size = Math.max(rect.width, rect.height) * 2
  const x = event.clientX ? event.clientX - rect.left : rect.width / 2
  const y = event.clientY ? event.clientY - rect.top : rect.height / 2

  // 2. 以触点为中心定位波纹，让扩散范围覆盖整个元素。
  const ripple = document.createElement('span')
  ripple.className = 'dl-ripple'
  ripple.style.width = `${size}px`
  ripple.style.height = `${size}px`
  ripple.style.left = `${x - size / 2}px`
  ripple.style.top = `${y - size / 2}px`

  // 3. 连续按压时移除最早的多余波纹，动画结束后清理节点。
  const existing = target.querySelectorAll('.dl-ripple')
  if (existing.length > 2) {
    existing[0].remove()
  }

  target.appendChild(ripple)
}

/**
 * 松手时重新播放回弹动画。
 * @param {HTMLElement} target 交互元素
 * @returns {void}
 */
function triggerRebound(target) {
  if (!target.classList.contains('is-pressing')) {
    return
  }
  // 1. 清除旧动画并触发布局计算，确保连续按压也能重新播放。
  target.classList.remove('is-pressing')
  target.classList.remove('is-rebounding')
  void target.offsetWidth
  target.classList.add('is-rebounding')
}

/** 动画结束事件统一委托给文档，避免为临时节点保留监听。 */
function finishAnimation({ target, animationName }) {
  if (animationName === 'dl-ripple-expand' && target.classList.contains('dl-ripple')) {
    target.remove()
  } else if (animationName === 'dl-press-rebound') {
    target.classList.remove('is-rebounding')
  }
}

/**
 * 为简历页安装一次全局指针动效。
 * @returns {() => void} 应用卸载时释放指针和动画监听
 */
export function installCvMotion() {
  // 1. 避免重复绑定全局事件，同一时间只记录一个按压目标。
  if (uninstall) {
    return uninstall
  }
  const controller = new AbortController()
  const { signal } = controller
  let activeTarget = null

  /**
   * 指针离开、取消或窗口失焦时清除按压状态。
   * @returns {void}
   */
  const cancelPress = () => {
    if (!activeTarget) {
      return
    }
    activeTarget.removeEventListener('pointerleave', cancelPress)
    activeTarget.classList.remove('is-pressing')
    activeTarget = null
  }

  // 2. 按下时切换目标，清理之前的回弹并生成波纹。
  function press(event) {
    if (event.button !== 0 && event.pointerType === 'mouse') {
      return
    }
    const target = event.target?.closest?.(INTERACTIVE_SELECTOR)
    if (!target || target.disabled) {
      return
    }

    cancelPress()
    activeTarget = target
    target.classList.remove('is-rebounding')
    // 交互后即锁定为已入场状态，避免回弹动画结束时重播入场动画。
    target.classList.add('is-revealed', 'is-pressing')
    target.addEventListener('pointerleave', cancelPress, { once: true })
    spawnRipple(target, event)
  }

  // 3. 正常松手播放回弹，意外中断只清理按压状态。
  function release() {
    if (!activeTarget) {
      return
    }
    const target = activeTarget
    target.removeEventListener('pointerleave', cancelPress)
    activeTarget = null
    triggerRebound(target)
  }

  document.addEventListener('pointerdown', press, { signal })
  document.addEventListener('pointerup', release, { signal })
  document.addEventListener('pointercancel', cancelPress, { signal })
  document.addEventListener('animationend', finishAnimation, { signal })
  window.addEventListener('blur', cancelPress, { signal })

  uninstall = () => {
    if (controller.signal.aborted) {
      return
    }
    cancelPress()
    controller.abort()
    uninstall = undefined
  }
  return uninstall
}
