<script setup>
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { ensureHeadingIds } from '@/utils/markdownAnchors.js'

/** 接收文章内容和阅读进度，用于同步当前标题和进度显示。 */
const props = defineProps({
  markdown: { type: String, required: true },
  progress: { type: Number, default: 0 }
})

const headings = ref([])
const activeId = ref('')
const tocBodyRef = ref(null)
const isMobile = ref(false)

let mediaQuery = null
let mediaQueryListener = null
let contentObserver = null
let headingObserver = null
let extractFrame = 0
let disposed = false

const readingPercent = computed(() => {
  return Math.round(Math.min(100, Math.max(0, props.progress || 0)))
})

const getHeaderOffset = () => {
  const header = document.querySelector('.site-header')
  const headerHeight = header?.getBoundingClientRect().height ?? 58
  return Math.round(headerHeight + 16)
}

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

const setupHeadingObserver = () => {
  headingObserver?.disconnect()

  if (!headings.value.length || typeof IntersectionObserver === 'undefined') {
    computeActiveHeading()
    return
  }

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

  computeActiveHeading()
}

/**
 * 从正文提取目录标题并同步当前章节。
 * @returns {void}
 */
const extractHeadings = () => {
  nextTick(() => {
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

    headings.value = list
    setupHeadingObserver()
  })
}

const scheduleExtractHeadings = () => {
  if (disposed || extractFrame) {
    return
  }
  extractFrame = requestAnimationFrame(() => {
    extractFrame = 0
    extractHeadings()
  })
}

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
 * 滚动到目录对应的标题。
 * @param {string} id 标题锚点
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

watch(() => props.markdown, () => {
  observeContent()
  extractHeadings()
})

watch(activeId, async () => {
  await nextTick()
  const container = tocBodyRef.value
  const activeItem = container?.querySelector('.toc-item.active')
  if (!activeItem || isMobile.value) {
    return
  }

  // 只滚动目录列表，避免跟随章节时带动正文。
  const bounds = container.getBoundingClientRect()
  const item = activeItem.getBoundingClientRect()
  if (item.top < bounds.top) {
    container.scrollBy({ top: item.top - bounds.top, behavior: 'smooth' })
  } else if (item.bottom > bounds.bottom) {
    container.scrollBy({ top: item.bottom - bounds.bottom, behavior: 'smooth' })
  }
})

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
