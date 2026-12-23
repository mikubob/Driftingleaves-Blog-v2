<script setup>
/**
 * 安全富文本渲染组件 - 展示经后端净化后的正文 HTML 并完成私密图片鉴权加载与代码高亮
 * 自动拦截指向后台接口的私密图片地址，通过带凭证请求换取临时 Object URL，并在内容切换或卸载时回收资源。
 */
import { nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { apiRoot, getImage } from '@/utils/request.js'
import highlighter from 'highlight.js/lib/common'
import { enhanceHtml } from '@/utils/markdown.js'
import '@/assets/styles/reading-content.scss'

// 组件入参：html 为后端已完成 XSS 清理的正文 HTML 字符串
const props = defineProps({ html: { type: String, default: '' } })

// 正文容器引用、图片加载错误提示以及请求取消与临时 URL 回收状态
const container = ref(null)
const error = ref('')
let controller
let objectUrls = []

/**
 * 中止未完成的图片请求并释放所有临时对象 URL
 * 在正文内容变更或组件卸载时调用，避免过期请求回写及浏览器内存泄漏。
 *
 * @returns {void}
 */
function cleanup() {
  controller?.abort()
  objectUrls.forEach((url) => URL.revokeObjectURL(url))
  objectUrls = []
}

// 监听 HTML 正文变化，依次解析节点、替换私密图片临时地址并挂载增强后的 DOM
watch(
  () => props.html,
  async (html) => {
    // 1. 清理上一次渲染的请求和临时 URL，初始化本次解析文档
    cleanup()
    error.value = ''
    const current = new AbortController()
    controller = current
    const document = new DOMParser().parseFromString(html, 'text/html')

    // 2. 遍历私密图片节点：先移除原地址防止浏览器直连报错，鉴权拉取后再替换为临时地址
    for (const image of document.querySelectorAll('img')) {
      const source = image.getAttribute('src') || ''
      if (source.startsWith(apiRoot + '/admin/')) {
        image.removeAttribute('src')
        try {
          const url = await getImage(source, current.signal)
          if (current.signal.aborted) {
            URL.revokeObjectURL(url)
            return
          }
          objectUrls.push(url)
          image.src = url
        } catch (failure) {
          if (failure.name === 'AbortError') {
            return
          }
          error.value = failure.message
        }
      }
    }

    // 3. 首次立即监听可能早于容器挂载，等待本轮 DOM 更新后再执行代码高亮并替换容器子节点
    await nextTick()
    if (!current.signal.aborted && container.value) {
      enhanceHtml(document.body, highlighter)
      container.value.replaceChildren(...document.body.childNodes)
    }
  },
  { immediate: true, flush: 'post' },
)

// 组件卸载时释放图片请求与 Object URL
onBeforeUnmount(cleanup)
</script>

<template>
  <p v-if="error" role="alert" class="error-text">{{ error }}</p>
  <div ref="container" class="rendered-content"></div>
</template>
