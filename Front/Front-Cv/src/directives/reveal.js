/**
 * 元素进入视口时触发平滑弹出，避免页面下方区块在滚动前就已播完入场动画。
 */
const observers = new WeakMap()

/**
 * 标记元素可见以触发入场动画。
 * @param {Element} el 待显示的元素
 * @returns {void}
 */
function revealElement(el) {
  el.classList.add('is-visible')
}

const sharedObserver =
  typeof IntersectionObserver === 'function'
    ? new IntersectionObserver(
        (entries) => {
          for (const entry of entries) {
            if (!entry.isIntersecting) {
              continue
            }
            // 首次进入观察区域后停止观察，滚动返回时无需重播。
            revealElement(entry.target)
            sharedObserver.unobserve(entry.target)
          }
        },
        {
          // threshold 为 0，避免超长卡片在视口占比不足时一直停在透明状态。
          threshold: 0,
          rootMargin: '80px 0px 0px 0px'
        }
      )
    : null

/**
 * 元素首次进入观察区域时播放入场动画。
 * @type {import("vue").ObjectDirective<HTMLElement>}
 */
export const vReveal = {
  /**
   * 观察入场元素，浏览器不支持观察时直接显示。
   * @param {HTMLElement} el 挂载的元素
   * @returns {void}
   */
  mounted(el) {
    el.classList.add('reveal-pop')
    if (!sharedObserver) {
      revealElement(el)
      return
    }
    observers.set(el, sharedObserver)
    sharedObserver.observe(el)
  },
  /**
   * 解除尚未入场的元素监听。
   * @param {HTMLElement} el 卸载的元素
   * @returns {void}
   */
  unmounted(el) {
    observers.get(el)?.unobserve(el)
    observers.delete(el)
  }
}
