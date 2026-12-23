<script setup>
/**
 * 文章目录组件 - 自动提取正文标题树并同步当前阅读章节与进度百分比
 * 负责监听正文 DOM 变化、计算吸顶导航偏移、高亮当前激活章节，并在移动端折叠为 details 面板。
 */
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { ensureHeadingIds } from '@/utils/markdown.js'

// 组件入参：正文 Markdown 源码与页面阅读进度百分比
const props = defineProps({
  markdown: { type: String, required: true },
  progress: { type: Number, default: 0 }
})

// 目录标题列表、当前高亮锚点、目录滚动容器与移动端断点状态
const headings = ref([])
const activeId = ref('')
const tocBodyRef = ref(null)
const isMobile = ref(false)

// DOM 观察器、媒体查询及节流帧句柄
let mediaQuery = null
let mediaQueryListener = null
let contentObserver = null
let headingObserver = null
let extractFrame = 0
let disposed = false

// 规范化后的阅读进度整数百分比（限制在 0~100 之间）
const readingPercent = computed(() => {
  return Math.round(Math.min(100, Math.max(0, props.progress || 0)))
})

/**
 * 计算考虑顶部固定导航栏后的正文滚动偏移量
 * 用于标题跳转定位与当前激活章节判定，防止目标标题被导航栏遮挡。
 *
 * @returns {number} 偏移像素值
 */
const getHeaderOffset = () => {
  const header = document.querySelector('.site-header')
  const headerHeight = header?.getBoundingClientRect().height ?? 58
  return Math.round(headerHeight + 16)
}

/**
 * 根据各标题当前视口位置计算应高亮的目录项
 * 从最后一个标题倒序查找，命中第一个越过顶栏基准线的章节。
 *
 * @returns {void}
 */
const computeActiveHeading = () => {
  const offset = getHeaderOffset() + 8

  for (let i = headings.value.length - 1; i >= 0; i--) {
    const el = headings.value[i].element
    if (el && el.getBoundingClientRect().top <= offset) {
      activeId.value = headings.value[i].id
      return
    }
  }

  activeId.value = headings.value[0]?.id ?? ''
}

/**
 * 重建标题交叉观察器以实时同步当前阅读章节
 * 在目录重建或视口断点切换时重新计算顶栏根边距并挂载监听。
 *
 * @returns {void}
 */
const setupHeadingObserver = () => {
  // 1. 断开旧观察器，无标题或环境不支持 IntersectionObserver 时直接兜底计算
  headingObserver?.disconnect()

  if (!headings.value.length || typeof IntersectionObserver === 'undefined') {
    computeActiveHeading()
    return
  }

  // 2. 创建新观察器并订阅全部标题节点
  headingObserver = new IntersectionObserver(
    () => {
      computeActiveHeading()
    },
    {
      root: null,
      rootMargin: `-${getHeaderOffset() + 8}px 0px 0px 0px`,
      threshold: 0
    }
  )

  headings.value.forEach((item) => {
    headingObserver?.observe(item.element)
  })

  // 3. 立即同步一次初始激活标题
  computeActiveHeading()
}

/**
 * 从文章正文容器提取全部标题节点并刷新目录与交叉监听
 * 提取前先补齐缺失的标题 id，并为每个标题写入 scrollMarginTop 以优化锚点定位。
 *
 * @returns {void}
 */
const extractHeadings = () => {
  nextTick(() => {
    // 1. 组件已卸载或正文容器尚未渲染时安全退出并清空目录
    if (disposed) {
      return
    }
    const el = document.querySelector('.article-content')
    if (!el) {
      headingObserver?.disconnect()
      headings.value = []
      activeId.value = ''
      return
    }

    // 2. 确保正文标题拥有唯一锚点 id，并收集标题文本、层级与 DOM 引用
    ensureHeadingIds(el)
    const nodes = el.querySelectorAll('h1, h2, h3, h4, h5, h6')
    const headerOffset = getHeaderOffset()
    const list = []

    nodes.forEach((node) => {
      const text = node.textContent.trim()
      const tocId = node.id

      node.style.scrollMarginTop = `${headerOffset}px`
      list.push({
        id: tocId,
        text,
        level: parseInt(node.tagName.charAt(1), 10),
        element: node
      })
    })

    // 3. 更新目录数据并重建章节高亮观察器
    headings.value = list
    setupHeadingObserver()
  })
}

/**
 * 使用 requestAnimationFrame 合并频繁的正文 DOM 变更回调，避免重复提取标题
 *
 * @returns {void}
 */
const scheduleExtractHeadings = () => {
  if (disposed || extractFrame) {
    return
  }
  extractFrame = requestAnimationFrame(() => {
    extractFrame = 0
    extractHeadings()
  })
}

/**
 * 监听文章正文容器的子树变更，确保异步渲染的 Markdown 标题也能纳入目录
 *
 * @returns {void}
 */
const observeContent = () => {
  const el = document.querySelector('.article-content')
  if (!el) {
    return
  }

  contentObserver?.disconnect()
  contentObserver = new MutationObserver(() => {
    scheduleExtractHeadings()
  })
  contentObserver.observe(el, {
    childList: true,
    subtree: true
  })
}

/**
 * 平滑滚动页面到指定锚点对应的标题位置
 *
 * @param {string} id 标题锚点标识
 * @returns {void}
 */
const scrollTo = (id) => {
  const target = headings.value.find((item) => item.id === id)
  const el = target?.element
  if (!el) {
    return
  }
  const top = window.scrollY + el.getBoundingClientRect().top - getHeaderOffset()
  window.scrollTo({ top: Math.max(0, top), behavior: 'smooth' })
}

// 正文源码变化时重新监听容器并提取目录
watch(() => props.markdown, () => {
  observeContent()
  extractHeadings()
})

// 桌面端激活章节变化时仅滚动目录自身容器，防止带动整页正文跳动
watch(activeId, async () => {
  await nextTick()
  const container = tocBodyRef.value
  const activeItem = container?.querySelector('.toc-item.active')
  if (!activeItem || isMobile.value) {
    return
  }

  const bounds = container.getBoundingClientRect()
  const item = activeItem.getBoundingClientRect()
  if (item.top < bounds.top) {
    container.scrollBy({ top: item.top - bounds.top, behavior: 'smooth' })
  } else if (item.bottom > bounds.bottom) {
    container.scrollBy({ top: item.bottom - bounds.bottom, behavior: 'smooth' })
  }
})

// 挂载后启动目录监听与移动端媒体查询同步
onMounted(() => {
  observeContent()
  extractHeadings()

  mediaQuery = window.matchMedia('(max-width: 960px)')
  isMobile.value = mediaQuery.matches
  mediaQueryListener = (event) => {
    isMobile.value = event.matches
    setupHeadingObserver()
  }
  mediaQuery.addEventListener('change', mediaQueryListener)
})

// 卸载前清理帧任务、观察器与媒体查询监听，防止内存泄漏
onUnmounted(() => {
  disposed = true
  if (extractFrame) {
    cancelAnimationFrame(extractFrame)
    extractFrame = 0
  }
  contentObserver?.disconnect()
  headingObserver?.disconnect()

  if (mediaQuery && mediaQueryListener) {
    mediaQuery.removeEventListener('change', mediaQueryListener)
  }
})
</script>

<template>
  <component :is="isMobile ? 'details' : 'div'" v-if="headings.length" class="toc-card">
    <component :is="isMobile ? 'summary' : 'div'" class="toc-header">
      <span class="toc-title"><i class="iconfont icon-guidang" aria-hidden="true" /> 目录</span>
      <span class="toc-progress">{{ readingPercent }}%</span>
      <span v-if="isMobile" class="toc-chevron" aria-hidden="true">⌄</span>
    </component>

    <nav ref="tocBodyRef" class="toc-body" aria-label="文章目录">
      <ul class="toc-list">
        <li
          v-for="h in headings"
          :key="h.id"
          class="toc-item"
          :class="[{ active: activeId === h.id }, `level-${h.level}`]"
        >
          <button
            type="button"
            class="toc-item-btn"
            :aria-current="activeId === h.id ? 'location' : undefined"
            @click="scrollTo(h.id)"
          >
            {{ h.text }}
          </button>
        </li>
      </ul>
    </nav>
  </component>
</template>

<style scoped>
.toc-card {
  width: 100%;
  border: 1px solid var(--blog-border);
  border-radius: 16px;
  background: var(--blog-card);
}

.toc-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 16px;
}

summary.toc-header {
  cursor: pointer;
  list-style: none;
}

summary.toc-header::-webkit-details-marker {
  display: none;
}

.toc-title {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-right: auto;
  font-size: 14px;
  font-weight: 700;
}

.toc-progress {
  padding: 0 8px;
  border-radius: 8px;
  background: var(--blog-hover);
  color: var(--blog-text2);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

.toc-chevron {
  transition: transform 0.2s;
}

.toc-card[open] .toc-chevron {
  transform: rotate(180deg);
}

.toc-body {
  max-height: min(60vh, calc(100dvh - 144px));
  overflow-y: auto;
  overscroll-behavior: contain;
  border-top: 1px solid var(--blog-hairline);
  padding: 8px;
  scrollbar-width: thin;
}

.toc-list {
  list-style: none;
  margin: 0;
  padding: 0;
}

.toc-item {
  border-radius: 8px;
  color: var(--blog-text2);
  font-size: 14px;
  overflow-wrap: anywhere;
}

.toc-item-btn {
  display: block;
  width: 100%;
  padding: 8px 12px;
  border: 0;
  border-radius: inherit;
  background: transparent;
  color: inherit;
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.toc-item-btn:focus-visible {
  outline-offset: -2px;
}

.toc-item:hover {
  color: var(--blog-text);
  background: var(--blog-hover);
}

.toc-item.active {
  color: var(--blog-accent);
  background: var(--blog-accent-bg);
  font-weight: 700;
}

.toc-item.level-2 .toc-item-btn {
  padding-inline-start: 24px;
}

.toc-item.level-3 .toc-item-btn {
  padding-inline-start: 36px;
}

.toc-item:is(.level-4, .level-5, .level-6) .toc-item-btn {
  padding-inline-start: 48px;
}

@media (max-width: 960px) {
  .toc-body {
    max-height: 40dvh;
  }
}
</style>
