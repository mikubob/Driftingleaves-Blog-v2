<script setup>
/**
 * 安全富文本渲染组件 - 将服务端净化后的评论/留言 HTML 挂载至 DOM 并按需高亮代码块
 * 负责为外链补充新窗口打开与安全 rel 属性，并利用渲染令牌避免异步加载高亮库引发的竞态覆盖。
 */
import { ref, watch } from 'vue'
import { enhanceHtml } from '@/utils/markdown.js'
import '@/assets/styles/reading-content.scss'

// highlight.js 模块加载 Promise 缓存，避免多条评论重复加载
let highlighterPromise = null

/**
 * 按需加载代码高亮核心库 highlight.js
 * 仅在检测到正文包含代码块时触发；加载失败时重置缓存并降级展示原始代码。
 *
 * @returns {Promise<object | null>} 高亮器实例，失败时返回 null
 */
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

// 组件入参：后端已做安全清洗的 HTML 字符串
const props = defineProps({
  html: { type: String, required: true },
})

// 渲染挂载容器与防并发乱序递增令牌
const container = ref(null)
let renderToken = 0

// 监听 HTML 内容与容器就绪状态，安全解析节点并按需执行代码高亮后替换挂载
watch(() => [props.html, container.value], async () => {
  if (!container.value) {
    return
  }
  // 1. 递增渲染令牌并解析服务端净化后的 HTML 字符串
  const currentToken = ++renderToken
  const content = new DOMParser().parseFromString(props.html, 'text/html')

  // 2. 为所有外链补齐新标签页打开与防 opener 泄露属性
  for (const element of content.querySelectorAll('a[href]')) {
    const value = element.getAttribute('href')
    if (/^https?:\/\//.test(value)) {
      element.setAttribute('target', '_blank')
      const allowOrigin = element.referrerPolicy === 'strict-origin-when-cross-origin'
      element.setAttribute('rel', allowOrigin ? 'noopener' : 'noopener noreferrer')
    }
  }

  // 3. 若内容存在代码块则按需加载高亮器并增强代码块，加载完成后校验令牌防止过期覆盖
  if (content.body.querySelector('pre > code')) {
    const highlighter = await loadHighlighter()
    if (currentToken !== renderToken || !container.value) {
      return
    }
    enhanceHtml(content.body, highlighter)
  }

  // 4. 将处理完成的子节点原子替换进目标容器
  container.value.replaceChildren(...content.body.childNodes)
}, { flush: 'post', immediate: true })
</script>

<template>
  <div
    ref="container"
    class="rendered-content"
  ></div>
</template>
