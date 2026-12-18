/**
 * 博客端全局交互动效：
 * 1. 按压回弹（按下 96%，松手 103% 再落回 100%）
 * 2. 波纹跟手（从指针按下坐标扩散）
 * 3. 弹性开关（切换时圆点横向拉成胶囊形，到达终点缩回圆形带轻微回弹）
 */

const PRESS_SELECTOR =
  '.el-button:not(.is-disabled), button:not(:disabled):not(.mobile-menu-btn):not(.theme-switch):not(.like-wrapper), .form-submit:not(:disabled), .btn-primary:not(:disabled), .btn-secondary:not(:disabled), .btn-danger-ghost:not(:disabled), .hot-filter-btn, .hot-item, a.article-card, .article-link-pill, .link-card'

const RIPPLE_EXCLUDE_SELECTOR = '.action-icon, .el-switch, .hot-item, a.article-card, .link-card, .segmented button'

/**
 * 在指针按下位置生成跟手扩散波纹（使用独立裁切层，不破坏焦点环与徽标）。
 * @param {HTMLElement} target
 * @param {PointerEvent} event 指针按下事件
 * @returns {void}
 */
function spawnRipple(target, event) {
  if (target.matches(RIPPLE_EXCLUDE_SELECTOR)) {
    return
  }

  const style = window.getComputedStyle(target)
  if (style.position === 'static') {
    target.style.position = 'relative'
  }

  const rect = target.getBoundingClientRect()
  if (!rect.width || !rect.height) {
    return
  }

  let layer = target.querySelector(':scope > .dl-ripple-layer')
  if (!layer) {
    layer = document.createElement('span')
    layer.className = 'dl-ripple-layer'
    layer.setAttribute('aria-hidden', 'true')
    target.appendChild(layer)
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

  const existing = layer.querySelectorAll('.dl-ripple')
  if (existing.length > 2) {
    existing[0].remove()
  }

  layer.appendChild(ripple)
  ripple.addEventListener(
    'animationend',
    () => {
      ripple.remove()
      if (!layer.childElementCount) {
        layer.remove()
      }
    },
    { once: true }
  )
}

/**
 * 触发松手回弹关键帧（96% -> 103% -> 100%）。
 * @param {HTMLElement} target 按压元素
 * @returns {void}
 */
function triggerRebound(target) {
  if (!target.classList.contains('is-pressing')) {
    return
  }
  target.classList.remove('is-pressing')
  target.classList.remove('is-rebounding')
  void target.offsetWidth
  target.classList.add('is-rebounding')
  target.addEventListener(
    'animationend',
    () => target.classList.remove('is-rebounding'),
    { once: true }
  )
}

/**
 * 为 Element Plus 开关触发胶囊形弹性形变。
 * @param {HTMLElement} switchEl 开关元素
 * @returns {void}
 */
function triggerSwitchStretch(switchEl) {
  const action = switchEl.querySelector('.el-switch__action')
  if (!action) {
    return
  }
  action.classList.remove('is-stretching')
  void action.offsetWidth
  action.classList.add('is-stretching')
  action.addEventListener(
    'animationend',
    () => action.classList.remove('is-stretching'),
    { once: true }
  )
}

/**
 * 安装博客端全局交互动效监听器。
 * @returns {Function} 应用卸载时取消按压并移除全局监听
 */
export function installBlogMotion() {
  const controller = new AbortController()
  const { signal } = controller
  let activeTarget = null

  const cancelPress = () => {
    if (!activeTarget) {
      return
    }
    activeTarget.removeEventListener('pointerleave', cancelPress)
    activeTarget.classList.remove('is-pressing')
    activeTarget = null
  }

  document.addEventListener('pointerdown', (event) => {
    if (event.button !== 0 && event.pointerType === 'mouse') {
      return
    }
    const target = event.target?.closest?.(PRESS_SELECTOR)
    if (!target) {
      return
    }

    cancelPress()
    activeTarget = target
    target.classList.remove('is-rebounding')
    target.classList.add('is-pressing')
    target.addEventListener('pointerleave', cancelPress, { once: true })
    spawnRipple(target, event)
  }, { signal })

  document.addEventListener('pointerup', () => {
    if (!activeTarget) {
      return
    }
    const target = activeTarget
    target.removeEventListener('pointerleave', cancelPress)
    activeTarget = null
    triggerRebound(target)
  }, { signal })

  document.addEventListener('pointercancel', cancelPress, { signal })
  window.addEventListener('blur', cancelPress, { signal })

  document.addEventListener('click', (event) => {
    const switchEl = event.target?.closest?.('.el-switch:not(.is-disabled)')
    if (switchEl) {
      triggerSwitchStretch(switchEl)
    }
  }, { signal })

  return () => {
    cancelPress()
    controller.abort()
  }
}
