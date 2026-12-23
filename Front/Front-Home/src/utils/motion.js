/**
 * 主页交互动效
 * 为链接和按钮添加按压回弹与指针波纹，重复安装时复用已有监听。
 */

const INTERACTIVE_SELECTOR = '.link, .theme-button, .feedback button'
let uninstall

/**
 * 在指针按下位置生成扩散波纹。
 * @param {HTMLElement} target 触发动效的元素
 * @param {PointerEvent} event 指针按下事件
 * @returns {void}
 */
function spawnRipple(target, event) {
  // 1. 根据元素尺寸和指针位置计算波纹范围。
  const rect = target.getBoundingClientRect()
  if (!rect.width || !rect.height) {
    return
  }

  const size = Math.max(rect.width, rect.height) * 2
  const x = event.clientX ? event.clientX - rect.left : rect.width / 2
  const y = event.clientY ? event.clientY - rect.top : rect.height / 2

  const ripple = document.createElement('span')
  ripple.className = 'dl-ripple'
  ripple.style.width = `${size}px`
  ripple.style.height = `${size}px`
  ripple.style.left = `${x - size / 2}px`
  ripple.style.top = `${y - size / 2}px`

  // 2. 连续按压时淘汰最早的波纹，动画结束后移除节点。
  const existing = target.querySelectorAll('.dl-ripple')
  if (existing.length > 2) {
    existing[0].remove()
  }

  target.appendChild(ripple)
}

/**
 * 松手时播放回弹动画。
 * @param {HTMLElement} target 触发动效的元素
 * @returns {void}
 */
function triggerRebound(target) {
  if (!target.classList.contains('is-pressing')) {
    return
  }
  // 1. 清除上次动画并触发布局计算，让连续点击也能重新播放。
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
 * 为主页可交互元素安装全局指针动效。
 * @returns {() => void} 应用卸载时释放指针和动画监听
 */
export function installHomeMotion() {
  // 1. 全局只注册一组监听，避免重复触发动效。
  if (uninstall) {
    return uninstall
  }
  const controller = new AbortController()
  const { signal } = controller
  let activeTarget = null

  /**
   * 取消按压状态，跳过松手回弹。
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

  // 2. 按下时清除旧动效，在当前元素上显示波纹。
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
    target.classList.add('is-pressing')
    target.addEventListener('pointerleave', cancelPress, { once: true })
    spawnRipple(target, event)
  }

  // 3. 正常松手时回弹，指针取消或窗口失焦时直接清理。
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
