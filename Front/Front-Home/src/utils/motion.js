/**
 * 主页端交互动效：按压回弹（96% -> 103% -> 100%）与波纹跟手。
 */

const INTERACTIVE_SELECTOR = '.link, .theme-button, .feedback button'
const reboundHandlers = new WeakMap()
let installed = false

/**
 * 移除上一次回弹尚未触发的结束监听。
 * @param {HTMLElement} target 触发动效的元素
 * @returns {void}
 */
function clearReboundListener(target) {
  const existing = reboundHandlers.get(target)
  if (existing) {
    target.removeEventListener('animationend', existing)
    reboundHandlers.delete(target)
  }
}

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
  ripple.addEventListener('animationend', () => ripple.remove(), { once: true })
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
  clearReboundListener(target)
  target.classList.remove('is-pressing')
  target.classList.remove('is-rebounding')
  void target.offsetWidth
  target.classList.add('is-rebounding')
  /**
   * 仅在目标自身的回弹动画结束后清理状态。
   * @param {AnimationEvent} event 动画结束事件
   * @returns {void}
   */
  const onAnimationEnd = (event) => {
    if (event.target !== target || event.animationName !== 'dl-press-rebound') {
      return
    }
    target.classList.remove('is-rebounding')
    clearReboundListener(target)
  }
  // 2. 保存回调，方便下次按压时提前移除。
  reboundHandlers.set(target, onAnimationEnd)
  target.addEventListener('animationend', onAnimationEnd)
}

/**
 * 为主页可交互元素安装全局指针动效。
 * @returns {void}
 */
export function installHomeMotion() {
  // 1. 全局只注册一组监听，避免重复触发动效。
  if (installed) {
    return
  }
  installed = true
  let activeTarget = null

  /**
   * 取消按压状态，跳过松手回弹。
   * @returns {void}
   */
  const cancelPress = () => {
    if (!activeTarget) {
      return
    }
    activeTarget.classList.remove('is-pressing')
    activeTarget = null
  }

  // 2. 按下时清除旧动效，在当前元素上显示波纹。
  document.addEventListener('pointerdown', (event) => {
    if (event.button !== 0 && event.pointerType === 'mouse') {
      return
    }
    const target = event.target?.closest?.(INTERACTIVE_SELECTOR)
    if (!target || target.disabled) {
      return
    }

    cancelPress()
    clearReboundListener(target)
    activeTarget = target
    target.classList.remove('is-rebounding')
    target.classList.add('is-pressing')
    target.addEventListener('pointerleave', cancelPress, { once: true })
    spawnRipple(target, event)
  })

  // 3. 正常松手时回弹，指针取消或窗口失焦时直接清理。
  document.addEventListener('pointerup', () => {
    if (!activeTarget) {
      return
    }
    const target = activeTarget
    activeTarget = null
    triggerRebound(target)
  })

  document.addEventListener('pointercancel', cancelPress)
  window.addEventListener('blur', cancelPress)
}
