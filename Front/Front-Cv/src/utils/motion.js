/**
 * 简历端交互动效模块 - 为按钮、导航及联系条目提供按压回弹与跟手波纹效果
 * 通过文档级事件委托统一管理 pointerdown/pointerup/animationend，避免为单个元素重复绑定监听。
 */

/**
 * 启用交互动效的目标元素选择器集合
 * 涵盖顶部工具栏按钮、可点击联系方式、章节导航链接、错误重试按钮与分批控制按钮。
 */
const INTERACTIVE_SELECTOR =
  '.bar-button, .contact-list li:has(a), .section-nav a, .error-message button, .batch-button'

/** 全局卸载函数引用，确保动效监听在应用生命周期内只安装一次。 */
let uninstall

/**
 * 在按下位置生成扩散波纹
 *
 * 将指针坐标换算为元素内局部坐标并以触点为中心生成波纹元素，
 * 同时限制同元素内的波纹数量防止快速连点堆积 DOM。
 *
 * @param {HTMLElement} target 交互元素
 * @param {PointerEvent} event 指针按下事件
 * @returns {void}
 */
function spawnRipple(target, event) {
  // 1. 将指针位置换算为元素内坐标，没有可见尺寸时跳过
  const rect = target.getBoundingClientRect()
  if (!rect.width || !rect.height) {
    return
  }

  const size = Math.max(rect.width, rect.height) * 2
  const x = event.clientX ? event.clientX - rect.left : rect.width / 2
  const y = event.clientY ? event.clientY - rect.top : rect.height / 2

  // 2. 以触点为中心定位波纹，让扩散范围覆盖整个元素
  const ripple = document.createElement('span')
  ripple.className = 'dl-ripple'
  ripple.style.width = `${size}px`
  ripple.style.height = `${size}px`
  ripple.style.left = `${x - size / 2}px`
  ripple.style.top = `${y - size / 2}px`

  // 3. 连续按压时移除最早的多余波纹，动画结束后清理节点
  const existing = target.querySelectorAll('.dl-ripple')
  if (existing.length > 2) {
    existing[0].remove()
  }

  target.appendChild(ripple)
}

/**
 * 松手时重新播放回弹动画
 *
 * 仅在元素仍处于按压状态时触发，移除旧类名并强制回流以支持连续点击重播动画。
 *
 * @param {HTMLElement} target 交互元素
 * @returns {void}
 */
function triggerRebound(target) {
  // 1. 仅处理处于按压态的目标元素，避免已取消按压时误播回弹
  if (!target.classList.contains('is-pressing')) {
    return
  }
  // 2. 清除旧动画并触发布局计算，确保连续按压也能重新播放
  target.classList.remove('is-pressing')
  target.classList.remove('is-rebounding')
  void target.offsetWidth
  target.classList.add('is-rebounding')
}

/**
 * 清理结束的波纹节点和回弹状态类
 *
 * 动画结束事件统一委托给文档处理，避免为临时波纹节点单独保留事件监听。
 *
 * @param {AnimationEvent} event 动画结束事件对象
 * @returns {void}
 */
function finishAnimation({ target, animationName }) {
  if (animationName === 'dl-ripple-expand' && target.classList.contains('dl-ripple')) {
    target.remove()
  } else if (animationName === 'dl-press-rebound') {
    target.classList.remove('is-rebounding')
  }
}

/**
 * 为简历页安装一次全局指针动效
 *
 * 幂等注册全局指针、动画结束及窗口失焦监听，实现按压回弹（96% -> 103% -> 100%）与跟手波纹，
 * 并返回用于在应用卸载时统一释放全部监听的清理函数。
 *
 * @returns {() => void} 应用卸载时释放指针和动画监听
 */
export function installCvMotion() {
  // 1. 避免重复绑定全局事件，同一时间只记录一个按压目标
  if (uninstall) {
    return uninstall
  }
  const controller = new AbortController()
  const { signal } = controller
  let activeTarget = null

  /**
   * 指针离开、取消或窗口失焦时清除按压状态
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

  /**
   * 响应指针按下事件，标记按压状态并生成扩散波纹
   *
   * @param {PointerEvent} event 指针按下事件
   * @returns {void}
   */
  function press(event) {
    // 1. 仅响应鼠标左键或非鼠标触控输入，并查找匹配的可用交互目标
    if (event.button !== 0 && event.pointerType === 'mouse') {
      return
    }
    const target = event.target?.closest?.(INTERACTIVE_SELECTOR)
    if (!target || target.disabled) {
      return
    }

    // 2. 清理上一个按压目标，锁定当前元素的已入场状态并追加按压样式
    cancelPress()
    activeTarget = target
    target.classList.remove('is-rebounding')
    // 交互后即锁定为已入场状态，避免回弹动画结束时重播入场动画
    target.classList.add('is-revealed', 'is-pressing')
    // 3. 绑定一次性离开监听以防拖离目标后残留按压态，并生成点击波纹
    target.addEventListener('pointerleave', cancelPress, { once: true })
    spawnRipple(target, event)
  }

  /**
   * 响应指针抬起事件，结束按压并播放回弹动画
   *
   * @returns {void}
   */
  function release() {
    if (!activeTarget) {
      return
    }
    const target = activeTarget
    target.removeEventListener('pointerleave', cancelPress)
    activeTarget = null
    triggerRebound(target)
  }

  // 2. 使用统一的 AbortSignal 注册文档与窗口级事件监听
  document.addEventListener('pointerdown', press, { signal })
  document.addEventListener('pointerup', release, { signal })
  document.addEventListener('pointercancel', cancelPress, { signal })
  document.addEventListener('animationend', finishAnimation, { signal })
  window.addEventListener('blur', cancelPress, { signal })

  // 3. 构造幂等卸载函数，先恢复按压元素状态再中止全部事件监听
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
