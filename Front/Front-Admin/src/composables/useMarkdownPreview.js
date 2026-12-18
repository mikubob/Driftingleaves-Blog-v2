import { apiRoot } from '../utils/request.js'
import { nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { config } from 'md-editor-v3'
import highlighter from 'highlight.js/lib/common'
import xss from 'xss'
import { createPreviewFilter } from '../utils/previewSanitizer.mjs'
import { uniqueHeadingId } from '../utils/markdownAnchors.mjs'
import 'md-editor-v3/lib/style.css'
import '../assets/styles/markdown-preview.scss'
import '../assets/styles/markdown-code.scss'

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
 * @param {string} key 偏好存储键
 * @returns {Object} 响应式排版偏好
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
 * @param {string} role 作者或读者标识
 * @returns {Object} 对应角色的排版偏好
 */
export function useMarkdownPreferences(role) {
  return role === 'author' ? authorTheme : readerTheme
}

/**
 * 清理 Markdown 渲染结果，并按路径复用需要鉴权的图片临时地址。
 * @param {Object} source 响应式正文
 * @param {Function} mapUrl 转换正文链接
 * @param {Function} loadImage 读取私密图片临时地址
 * @param {Object|null} [resetKey] 变化时清空图片缓存的响应式值
 * @returns {Object} 渲染引用、错误和预览回调
 */
export function useMarkdownRendering(source, mapUrl, loadImage, resetKey = null) {
  const renderer = ref(null)
  const error = ref('')
  // 按后端路径缓存每张私密图片的加载状态与 ObjectURL，避免编辑正文时反复重新拉取。
  const images = new Map()
  const usedHeadings = new Set()

  /**
   * 按正文顺序为标题分配唯一锚点。
   * @param {Object} heading 标题文本与序号
   * @returns {string} 当前标题锚点
   */
  function headingId({ text, index }) {
    if (index === 1) {
      usedHeadings.clear()
    }
    return uniqueHeadingId(text, usedHeadings)
  }

  /**
   * 释放单个图片缓存项的请求与临时地址。
   * @param {Object} entry 图片缓存项
   * @returns {void}
   */
  function releaseImage(entry) {
    entry.controller.abort()
    if (entry.url) {
      URL.revokeObjectURL(entry.url)
    }
  }

  /**
   * 回收全部已缓存的图片请求与临时地址。
   * @returns {void}
   */
  function cleanup() {
    for (const entry of images.values()) {
      releaseImage(entry)
    }
    images.clear()
  }

  watch(source, (value) => {
    error.value = ''
    if (!value) {
      cleanup()
    }
  }, { flush: 'sync' })
  if (resetKey) {
    watch(resetKey, () => {
      cleanup()
      error.value = ''
      // 例如新建草稿保存后 id 变更但正文未变，需触发重渲染以重建私密图片临时地址。
      if (source.value) {
        nextTick(() => renderer.value?.rerender())
      }
    }, { flush: 'sync' })
  }
  onBeforeUnmount(cleanup)

  /**
   * 过滤预览内容并加载受保护的图片。
   * @param {string} html 预览原文
   * @returns {string} 处理后的预览内容
   */
  function sanitize(html) {
    // 1. 过滤不允许的标记后再分配标题锚点。
    const document = new DOMParser().parseFromString(filter.process(html), 'text/html')
    // 原始 HTML 标题也使用相同去重规则，目录与正文都读取最终 id。
    const used = new Set()
    for (const heading of document.querySelectorAll('h1,h2,h3,h4,h5,h6')) {
      heading.id = uniqueHeadingId(heading.textContent, used)
    }
    // 2. 区分普通链接和私密图片，按路径复用加载结果。
    const referenced = new Set()
    for (const element of document.querySelectorAll('img[src], a[href]')) {
      const attribute = element.tagName === 'A' ? 'href' : 'src'
      const value = mapUrl(element.getAttribute(attribute))
      if (element.tagName === 'A') {
        element.setAttribute('href', value)
        element.setAttribute('rel', 'nofollow noopener noreferrer')
        continue
      }
      if (!loadImage || !value.startsWith(apiRoot + '/admin/')) {
        element.setAttribute('src', value)
        continue
      }
      referenced.add(value)
      // 清理函数同步返回，私密图片拿到 Blob 后才允许浏览器加载。
      element.removeAttribute('src')
      const cached = images.get(value)
      const canRetryFailed = cached?.failedAt && Date.now() - cached.failedAt > 5000
      if (cached?.url) {
        element.src = cached.url
      } else if (!cached || canRetryFailed) {
        const entry = { controller: new AbortController(), url: null, failedAt: 0 }
        images.set(value, entry)
        loadImage(value, entry.controller.signal).then(async url => {
          if (entry.controller.signal.aborted || images.get(value) !== entry) {
            URL.revokeObjectURL(url)
            return
          }
          entry.url = url
          await nextTick()
          renderer.value?.rerender()
        }).catch(failure => {
          if (!entry.controller.signal.aborted && images.get(value) === entry) {
            entry.failedAt = Date.now()
            error.value = failure.message
          }
        })
      }
    }
    // 3. 取消过期请求并释放已移除图片的临时地址。
    for (const [key, entry] of images.entries()) {
      if (!referenced.has(key)) {
        releaseImage(entry)
        images.delete(key)
      }
    }
    return document.body.innerHTML
  }

  /**
   * 为新渲染的代码块绑定折叠和复制操作。
   * @returns {Promise<void>}
   */
  async function onRendered() {
    await nextTick()
    const root = renderer.value?.$el
    // 快速反向切换时，从代码块当前显示的高度继续动画。
    // 1. 只为尚未绑定的代码块安装折叠动画。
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

    // 2. 让鼠标和键盘共用复制逻辑，优先复制原始代码。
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
    // 3. 允许键盘聚焦并横向滚动长代码。
    for (const block of root?.querySelectorAll('.md-editor-code-block') || []) {
      block.tabIndex = 0
      block.setAttribute('aria-label', '代码，可横向滚动')
    }
  }

  return { renderer, error, sanitize, headingId, onRendered }
}
