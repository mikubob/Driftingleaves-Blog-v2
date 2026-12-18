import { nextTick, ref, watch } from 'vue'
import { config } from 'md-editor-v3'
import highlighter from 'highlight.js/lib/common'
import xss from 'xss'
import { createPreviewFilter } from '@/utils/previewSanitizer.mjs'
import { uniqueHeadingId } from '@/utils/markdownAnchors.mjs'
import 'md-editor-v3/lib/style.css'
import '@/assets/styles/markdown-preview.scss'
import '@/assets/styles/markdown-code.scss'

export const previewThemes = ['default', 'github', 'vuepress', 'mk-cute', 'smart-blue', 'cyanosis']
const filter = createPreviewFilter(xss)

// 使用本地高亮资源，普通换行与后端 CommonMark 保持一致。
config({
  editorExtensions: { highlight: { instance: highlighter } },
  markdownItConfig(md) {
    md.set({ html: true, breaks: false, linkify: true })
    md.disable(['strikethrough'])
    // 内置高亮会裁掉首尾换行，另存代码原文供复制使用。
    for (const name of ['fence', 'code_block']) {
      const render = md.renderer.rules[name]
      md.renderer.rules[name] = (tokens, index, options, environment, renderer) => {
        const html = render(tokens, index, options, environment, renderer)
        const source = encodeURIComponent(tokens[index].content)
        return html.replace('<pre', `<pre data-code-source="${source}"`)
      }
    }
  },
  markdownItPlugins: plugins => plugins.filter(plugin => ['image', 'taskList', 'heading', 'code'].includes(plugin.type)),
})

/** 仅保存当前读者的排版偏好，监听随文章组件卸载。 */
export function useMarkdownPreferences() {
  const key = 'dl-reader-markdown-theme'
  let stored
  try {
    stored = localStorage.getItem(key)
  } catch {
    // 浏览器禁用存储时仍允许本页切换。
  }
  const preference = ref(previewThemes.includes(stored) ? stored : 'github')
  watch(preference, value => {
    try {
      localStorage.setItem(key, value)
    } catch {
      // 浏览器禁用存储时只保留本页偏好。
    }
  })
  return preference
}

/**
 * 过滤公开文章的 Markdown 渲染结果并管理代码交互。
 * @param {Function} mapUrl 用服务端返回的映射替换公开资源地址
 * @returns {object} 渲染器引用和预览回调
 */
export function useMarkdownRendering(mapUrl) {
  const renderer = ref(null)
  const usedHeadings = new Set()

  function headingId({ text, index }) {
    if (index === 1) {
      usedHeadings.clear()
    }
    return uniqueHeadingId(text, usedHeadings)
  }

  /**
   * 过滤预览内容，统一标题锚点并转换资源地址。
   * @param {string} html 预览生成的HTML
   * @returns {string} 清理后的正文
   */
  function sanitize(html) {
    // 1. 先过滤不允许的标记，再解析正文。
    const document = new DOMParser().parseFromString(filter.process(html), 'text/html')
    // 2. 原始 HTML 标题也使用相同去重规则，目录与正文都读取最终 id。
    const used = new Set()
    for (const heading of document.querySelectorAll('h1,h2,h3,h4,h5,h6')) {
      heading.id = uniqueHeadingId(heading.textContent, used)
    }
    // 3. 分别处理链接和图片，只展示公开资源。
    for (const element of document.querySelectorAll('img[src], a[href]')) {
      const attribute = element.tagName === 'A' ? 'href' : 'src'
      const value = mapUrl(element.getAttribute(attribute))
      if (element.tagName === 'A') {
        const mapped = value !== element.getAttribute(attribute)
        element.setAttribute('href', value)
        element.setAttribute('rel', mapped ? 'nofollow noopener' : 'nofollow noopener noreferrer')
        if (mapped) {
          element.setAttribute('referrerpolicy', 'strict-origin-when-cross-origin')
        }
        continue
      }
      element.setAttribute('src', value)
    }
    return document.body.innerHTML
  }

  /**
   * 等待预览更新后为代码块绑定折叠交互。
   * @returns {Promise<void>}
   */
  async function onRendered() {
    await nextTick()
    const root = renderer.value?.$el
    // 快速反向切换时，从代码块当前显示的高度继续动画。
    for (const details of root?.querySelectorAll('details.md-editor-code') || []) {
      const summary = details.querySelector(':scope > summary')
      if (!summary || summary.onclick) {
        continue
      }

      let animation
      let expanding
      summary.onclick = event => {
        if (event.defaultPrevented || event.target.closest('a, button, input, label, [role="button"]')) {
          return
        }

        event.preventDefault()
        const startHeight = details.offsetHeight
        expanding = animation ? !expanding : !details.open
        if (animation) {
          animation.onfinish = null
          animation.cancel()
        }
        details.open = true

        const borderHeight = details.offsetHeight - details.clientHeight
        const endHeight = expanding ? details.offsetHeight : summary.offsetHeight + borderHeight
        animation = details.animate(
          [{ height: `${startHeight}px` }, { height: `${endHeight}px` }],
          { duration: 240, easing: 'cubic-bezier(0.2, 0, 0, 1)', fill: 'both' },
        )
        animation.onfinish = () => {
          details.open = expanding
          animation.cancel()
          animation = undefined
        }
      }
    }

    for (const copy of root?.querySelectorAll('.md-editor-copy-button') || []) {
      copy.setAttribute('role', 'button')
      copy.setAttribute('tabindex', '0')
      copy.setAttribute('aria-label', '复制代码')
      copy.setAttribute('aria-live', 'polite')
      copy.setAttribute('data-processed', 'true')
      copy.onclick = async event => {
        event.preventDefault()
        event.stopPropagation()
        const pre = copy.closest('.md-editor-code')?.querySelector('pre')
        if (!pre) {
          return
        }
        try {
          const source = pre.hasAttribute('data-code-source')
            ? decodeURIComponent(pre.getAttribute('data-code-source')) : pre.textContent
          await navigator.clipboard.writeText(source)
          copy.textContent = '已复制'
        } catch {
          copy.textContent = '复制失败，请手动选择'
        }
      }
      copy.onkeydown = event => {
        if (event.key === 'Enter' || event.key === ' ') {
          event.preventDefault()
          copy.click()
        }
      }
    }
    for (const block of root?.querySelectorAll('.md-editor-code-block') || []) {
      block.tabIndex = 0
      block.setAttribute('aria-label', '代码，可横向滚动')
    }
  }

  return { renderer, sanitize, headingId, onRendered }
}
