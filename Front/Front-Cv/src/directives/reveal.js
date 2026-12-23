/**
 * 滚动入场动画指令模块 - 为简历章节标题、时间线和技能条目提供首次可见浮现效果
 * 复用单个 IntersectionObserver 监听所有挂载元素，不支持该 API 时直接回退为立即显示。
 */

/**
 * 标记元素可见以触发入场动画
 *
 * @param {Element} el 待显示的元素
 * @returns {void}
 */
function revealElement(el) {
  el.classList.add('is-visible')
}

/**
 * 全局共享的视口交叉观察器
 * 所有带 v-reveal 指令的节点复用同一实例，避免为每个卡片重复创建观察器。
 */
const sharedObserver =
  typeof IntersectionObserver === 'function'
    ? new IntersectionObserver(
        (entries) => {
          // 1. 遍历发生可见性变化的目标元素，忽略尚未进入观察区域的节点
          for (const entry of entries) {
            if (!entry.isIntersecting) {
              continue
            }
            // 2. 首次进入观察区域后点亮可见状态并停止观察，滚动返回时无需重播
            revealElement(entry.target)
            sharedObserver.unobserve(entry.target)
          }
        },
        {
          // threshold 为 0，避免超长卡片在视口占比不足时一直停在透明状态
          threshold: 0,
          rootMargin: '80px 0px 0px 0px'
        }
      )
    : null

/**
 * 元素首次进入观察区域时播放入场动画
 *
 * 挂载时统一追加基础动效类并注册观察，卸载时及时解除监听防止内存泄漏。
 *
 * @type {import("vue").ObjectDirective<HTMLElement>}
 */
export const vReveal = {
  /**
   * 观察入场元素，浏览器不支持观察时直接显示
   *
   * @param {HTMLElement} el 挂载的元素
   * @returns {void}
   */
  mounted(el) {
    // 1. 标记元素启用入场过渡样式
    el.classList.add('reveal-pop')
    // 2. 环境不支持 IntersectionObserver 时直接显示，否则加入共享观察器
    if (!sharedObserver) {
      revealElement(el)
      return
    }
    sharedObserver.observe(el)
  },
  /**
   * 解除尚未入场的元素监听
   *
   * @param {HTMLElement} el 卸载的元素
   * @returns {void}
   */
  unmounted(el) {
    sharedObserver?.unobserve(el)
  }
}
