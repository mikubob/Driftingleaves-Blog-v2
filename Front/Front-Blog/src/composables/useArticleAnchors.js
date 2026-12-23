/**
 * 文章锚点组合式模块 - 管理文章正文渲染后的标题 ID 补齐与页内锚点平滑跳转
 * 协作于文章详情页与 Markdown 工具，保留浏览器原生 URL 片段历史记录与键盘辅助导航能力。
 */
import { nextTick, onBeforeUnmount, onMounted } from 'vue'
import { ensureHeadingIds, findFragmentTarget } from '@/utils/markdown.js'

/**
 * 绑定文章正文容器的锚点恢复与点击跳转逻辑
 * 在内容渲染完成后补齐缺失的标题 ID，并监听浏览器 hashchange 同步滚动定位。
 *
 * @param {import('vue').Ref<HTMLElement|null>} contentRef 当前文章正文容器引用
 * @returns {{ onContentRendered: Function, onAnchorClick: Function }} 渲染后回调与锚点点击处理器
 */
export const useArticleAnchors = (contentRef) => {
  let active = true

  /**
   * 按指定滚动方式将视口定位到 URL 片段对应的目标元素
   *
   * @param {string} hash 地址栏或链接中的片段标识（如 #section-1）
   * @param {ScrollBehavior} [behavior='smooth'] 滚动过渡模式
   * @returns {boolean} 是否找到目标元素并触发滚动
   */
  const scrollToFragment = (hash, behavior = 'smooth') => {
    const target = findFragmentTarget(contentRef.value, hash)
    if (!target) {
      return false
    }
    target.scrollIntoView({ block: 'start', behavior })
    return true
  }

  /**
   * 立即恢复当前地址栏 hash 对应的页面滚动位置
   *
   * @returns {boolean} 是否成功定位到锚点元素
   */
  const restoreFragment = () => scrollToFragment(window.location.hash, 'auto')

  /**
   * 文章正文 DOM 更新完成后补齐标题锚点并恢复初始片段定位
   *
   * @returns {Promise<void>} 异步等待 DOM 提交后完成
   */
  const onContentRendered = async () => {
    // 1. 等待 Vue 完成最新正文 DOM 渲染
    await nextTick()
    if (!active) {
      return
    }
    // 2. 补齐缺失的标题 ID，再按当前地址栏 hash 恢复定位
    ensureHeadingIds(contentRef.value)
    restoreFragment()
  }

  /**
   * 拦截正文内页内锚点的左键普通点击，使用原生 hash 导航并平滑滚动
   * 组合键点击（如 Ctrl/Meta 新标签打开）直接放行，保留浏览器默认行为。
   *
   * @param {MouseEvent} event 容器捕获到的点击事件
   * @returns {void}
   */
  const onAnchorClick = (event) => {
    // 1. 仅处理无修饰键的鼠标左键点击，保留新标签打开等原生手势
    if (
      event.button !== 0 ||
      event.ctrlKey ||
      event.metaKey ||
      event.shiftKey ||
      event.altKey
    ) {
      return
    }
    // 2. 确认点击目标属于当前正文容器内的页内锚点链接
    const link = event.target.closest('a[href^="#"]')
    if (!link || !contentRef.value?.contains(link)) {
      return
    }
    const hash = link.getAttribute('href')
    if (!findFragmentTarget(contentRef.value, hash)) {
      return
    }
    // 3. 阻止默认瞬跳，更新原生 hash 保留历史与分享链接，再平滑滚动到目标位置
    event.preventDefault()
    if (window.location.hash !== hash) {
      window.location.hash = hash
    }
    scrollToFragment(hash)
  }

  onMounted(() => window.addEventListener('hashchange', restoreFragment))
  onBeforeUnmount(() => {
    active = false
    window.removeEventListener('hashchange', restoreFragment)
  })

  return { onContentRendered, onAnchorClick }
}
