import { nextTick, onBeforeUnmount, ref, watch } from 'vue'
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

/**
 * 保存本机偏好，监听随页面存活，关闭预览弹窗后仍能继续保存。
 * @param {string} key 本地存储键
 * @returns {import('vue').Ref<string>} 排版主题
 */
function storedPreference(key) {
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

const authorTheme = storedPreference('dl-author-markdown-theme')
const readerTheme = storedPreference('dl-reader-markdown-theme')

/**
 * 作者与读者使用各自的排版，不写入文章。
 * @param {string} role 作者或读者
 * @returns {import('vue').Ref<string>} 当前主题
 */
export function useMarkdownPreferences(role) {
  return role === 'author' ? authorTheme : readerTheme
}

/**
 * 清理 Markdown 渲染结果，并管理需要鉴权的图片临时地址。
 * @param {import('vue').WatchSource} source 正文数据源
 * @param {Function} mapUrl 转换资源地址
 * @param {Function} [loadImage] 加载私密图片并返回临时地址
 * @returns {object} 渲染器引用、错误和预览回调
 */
export function useMarkdownRendering(source, mapUrl, loadImage) {
  const renderer = ref(null)
  const error = ref('')
  const images = new Map()
  let controller = new AbortController()
  const usedHeadings = new Set()

  function headingId({ text, index }) {
    if (index === 1) {
      usedHeadings.clear()
    }
    return uniqueHeadingId(text, usedHeadings)
  }

  /**
   * 取消图片请求并释放已生成的临时地址。
   * @returns {void}
   */
  function cleanup() {
    controller.abort()
    for (const url of images.values()) {
      if (url) {
        URL.revokeObjectURL(url)
      }
    }
    images.clear()
  }

  watch(source, () => {
    cleanup()
    controller = new AbortController()
    error.value = ''
  }, { flush: 'sync' })
  onBeforeUnmount(cleanup)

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
    // 3. 分别处理链接和图片，私密图片等待授权加载。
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
      if (!loadImage || !value.startsWith('/api/v1/admin/')) {
        element.setAttribute('src', value)
        continue
      }
      // 清理函数同步返回，私密图片拿到 Blob 后才允许浏览器加载。
      element.removeAttribute('src')
      if (images.get(value)) {
        element.src = images.get(value)
      } else if (!images.has(value)) {
        images.set(value, null)
        const current = controller
        loadImage(value, current.signal).then(async url => {
          if (current.signal.aborted) {
            URL.revokeObjectURL(url)
            return
          }
          images.set(value, url)
          await nextTick()
          renderer.value?.rerender()
        }).catch(failure => {
          if (!current.signal.aborted) {
            error.value = failure.message
          }
        })
      }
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
        const pre = copy.closest('.md-editor-code').querySelector('pre')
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

  return { renderer, error, sanitize, headingId, onRendered }
}
