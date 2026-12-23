/**
 * 全局交互动效工具模块 - 为管理端按钮与开关统一注入按压回弹、跟手波纹与弹性形变动效
 * 在应用启动时通过事件委托全局挂载，无需侵入单个业务组件，应用卸载时统一注销全部监听
 */

/**
 * 参与按压回弹与波纹反馈的按钮选择器
 * 排除禁用按钮以及移动端菜单按钮
 */
const PRESS_SELECTOR = '.el-button:not(.is-disabled), button:not(:disabled):not(.mobile-menu-btn)'

/**
 * 在指针按下坐标处生成跟手扩散波纹
 * 使用独立裁切层承载波纹动画，避免给按钮本体设置 overflow: hidden 裁掉外部焦点环或角标
 *
 * @param {HTMLElement} target 被按下的按钮元素
 * @param {PointerEvent} event 指针按下事件对象
 * @returns {void}
 */
function spawnRipple(target, event) {
  // 1. 排除开关组件，确保按钮具备定位上下文并校验按钮可见尺寸
  if (target.classList.contains('el-switch')) {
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

  // 2. 复用或创建独立的波纹裁切层，并以按下坐标为中心计算覆盖按钮的波纹直径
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

  // 3. 限制连点场景下同时存在的波纹节点数量，动画结束后自动清理空裁切层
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
 * 在正常松手时触发按钮回弹关键帧动画（96% -> 103% -> 100%）
 *
 * @param {HTMLElement} target 结束按压的按钮元素
 * @returns {void}
 */
function triggerRebound(target) {
  // 1. 仅对仍处于按压态的按钮执行回弹
  if (!target.classList.contains('is-pressing')) {
    return
  }
  // 2. 移除按压态并通过强制回流重启回弹关键帧，动画结束后清理类名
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
 * 为 Element Plus 开关滑块触发切换时的胶囊形弹性形变动画
 *
 * @param {HTMLElement} switchEl 开关根元素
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
 * 安装管理端全局交互动效事件委托监听器
 * 通过单个 AbortController 统一托管所有全局事件，返回的清理函数用于应用卸载时彻底释放监听
 *
 * @returns {() => void} 卸载动效并清理残留按压状态的注销函数
 */
export function installAdminMotion() {
  const controller = new AbortController()
  const options = { signal: controller.signal }
  let activeTarget = null

  /**
   * 取消当前按钮的按压状态，指针移出、中断或失焦时直接复位不触发回弹
   *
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

  // 1. 监听指针按下：仅响应鼠标左键或触控按下，同一时刻只保持一个活动按压按钮并生成波纹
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
  }, options)

  // 2. 监听指针抬起、取消与窗口失焦：正常松手触发回弹，其余异常中断仅清理按压样式
  document.addEventListener('pointerup', () => {
    if (!activeTarget) {
      return
    }
    const target = activeTarget
    target.removeEventListener('pointerleave', cancelPress)
    activeTarget = null
    triggerRebound(target)
  }, options)

  document.addEventListener('pointercancel', cancelPress, options)
  window.addEventListener('blur', cancelPress, options)

  // 3. 监听开关点击事件（同时兼容键盘空格/回车触发的 click），播放弹性形变动画
  document.addEventListener('click', (event) => {
    const switchEl = event.target?.closest?.('.el-switch:not(.is-disabled)')
    if (switchEl) {
      triggerSwitchStretch(switchEl)
    }
  }, options)

  return () => {
    cancelPress()
    controller.abort()
  }
}
