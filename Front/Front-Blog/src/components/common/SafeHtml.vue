<script setup>
import { ref, watch } from 'vue'
import { enhanceHtml } from '@/utils/enhanceHtml.mjs'
import '@/assets/styles/reading-content.scss'

let highlighterPromise = null

/** 仅在内容包含代码块时按需加载 highlight.js；失败时重置缓存并降级展示原文。 */
function loadHighlighter() {
  if (!highlighterPromise) {
    highlighterPromise = import('highlight.js/lib/common')
      .then((module) => module.default)
      .catch(() => {
        highlighterPromise = null
        return null
      })
  }
  return highlighterPromise
}

/** 展示服务端清理后的 Markdown 留言。 */
const props = defineProps({
  html: { type: String, required: true },
})
const container = ref(null)
let renderToken = 0

// 只接收后端清理后的留言 HTML，保留服务端返回的附件路径。
watch(() => [props.html, container.value], async () => {
  if (!container.value) {
    return
  }
  const currentToken = ++renderToken
  const content = new DOMParser().parseFromString(props.html, 'text/html')
  for (const element of content.querySelectorAll('a[href]')) {
    const value = element.getAttribute('href')
    if (/^https?:\/\//.test(value)) {
      element.setAttribute('target', '_blank')
      const allowOrigin = element.referrerPolicy === 'strict-origin-when-cross-origin'
      element.setAttribute('rel', allowOrigin ? 'noopener' : 'noopener noreferrer')
    }
  }
  if (content.body.querySelector('pre > code')) {
    const highlighter = await loadHighlighter()
    if (currentToken !== renderToken || !container.value) {
      return
    }
    enhanceHtml(content.body, highlighter)
  }
  container.value.replaceChildren(...content.body.childNodes)
}, { flush: 'post', immediate: true })
</script>

<template>
  <div
    ref="container"
    class="rendered-content"
  ></div>
</template>
