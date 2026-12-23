/**
 * Markdown 预览组合式模块 - 配置文章预览高亮插件、读者排版主题偏好及正文安全过滤与代码块交互
 * 负责初始化 md-editor-v3 渲染规则，对公开文章 HTML 执行 XSS 清理、统一标题锚点，并增强代码折叠与复制体验。
 */
import { nextTick, ref, watch } from 'vue'
import { config } from 'md-editor-v3'
import highlighter from 'highlight.js/lib/common'
import xss from 'xss'
import { createPreviewFilter, uniqueHeadingId } from '@/utils/markdown.js'
import 'md-editor-v3/lib/style.css'
import '@/assets/styles/markdown.scss'

/**
 * 博客文章正文支持的 Markdown 排版主题白名单
 */
export const previewThemes = ['default', 'github', 'vuepress', 'mk-cute', 'smart-blue', 'cyanosis']

/**
 * 文章预览专用的 XSS 过滤器实例，保留排版标记与静态折叠图标
 */
const filter = createPreviewFilter(xss)

// 配置全局 Markdown 预览器：使用本地高亮资源，普通换行规则与后端 CommonMark 保持一致。
config({
  editorExtensions: { highlight: { instance: highlighter } },
  markdownItConfig(md) {
    md.set({ html: true, breaks: false, linkify: true })
    md.disable(['strikethrough'])
    // 内置高亮渲染会裁掉代码首尾换行，额外将代码原文编码写入 data-code-source 供复制按钮使用。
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
 * 管理当前读者的文章 Markdown 排版主题偏好
 * 读取并持久化浏览器本地偏好；监听作用域随文章组件自动销毁。
 *
 * @returns {import('vue').Ref<string>} 当前生效的排版主题名称
 */
export function useMarkdownPreferences() {
  const key = 'dl-reader-markdown-theme'
  // 1. 尝试从本地存储读取历史主题偏好，禁用存储时安全忽略
  let stored
  try {
    stored = localStorage.getItem(key)
  } catch {
    // 浏览器禁用存储时仍允许本页切换。
  }
  // 2. 校验是否在主题白名单内，非法或缺失时回退为 github
  const preference = ref(previewThemes.includes(stored) ? stored : 'github')
  // 3. 主题变更时同步写回本地存储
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
 * 管理公开文章 Markdown 渲染结果的清洗、目录锚点生成与代码块交互增强
 *
 * @returns {object} 包含渲染器组件引用、HTML 过滤函数、标题 ID 生成器与渲染后回调
 */
export function useMarkdownRendering() {
  const renderer = ref(null)
  const usedHeadings = new Set()

  /**
   * 为目录与正文标题生成文章内唯一的锚点 ID
   * 每轮从第一个标题（index === 1）开始清空去重集合。
   *
   * @param {object} params 渲染器传入的标题信息
   * @param {string} params.text 标题纯文本
   * @param {number} params.index 当前标题序号（从 1 开始）
   * @returns {string} 去重后的标题锚点 ID
   */
  function headingId({ text, index }) {
    if (index === 1) {
      usedHeadings.clear()
    }
    return uniqueHeadingId(text, usedHeadings)
  }

  /**
   * 过滤预览 HTML，统一标题锚点并为外链及图片补充防盗链所需的来源策略
   *
   * @param {string} html 预览组件生成的原始 HTML 字符串
   * @returns {string} 经过安全清洗与属性补齐后的正文 HTML
   */
  function sanitize(html) {
    // 1. 先经 XSS 白名单过滤危险标签和属性，再交由 DOMParser 解析正文
    const document = new DOMParser().parseFromString(filter.process(html), 'text/html')
    // 2. 对正文中所有标题（含原生 HTML 标题）应用统一去重规则，确保目录与正文锚点一致
    const used = new Set()
    for (const heading of document.querySelectorAll('h1,h2,h3,h4,h5,h6')) {
      heading.id = uniqueHeadingId(heading.textContent, used)
    }
    // 3. 统一为外链添加安全关系属性，并为链接与图片设置来源策略以配合 CDN Referer 防盗链
    for (const element of document.querySelectorAll('img[src], a[href]')) {
      if (element.tagName === 'A') {
        element.setAttribute('rel', 'nofollow noopener')
      }
      element.setAttribute('referrerpolicy', 'strict-origin-when-cross-origin')
    }
    return document.body.innerHTML
  }

  /**
   * 在正文预览 DOM 更新后，为代码块绑定平滑折叠动画、一键复制与键盘无障碍支持
   *
   * @returns {Promise<void>} 交互增强绑定完成后结束
   */
  async function onRendered() {
    await nextTick()
    const root = renderer.value?.$el
    // 1. 为可折叠代码块绑定平滑高度动画；快速反向点击时从当前可视高度无缝衔接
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

    // 2. 接管代码复制按钮：补充无障碍属性，优先复制未裁切首尾换行的代码原文并支持键盘触发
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

    // 3. 为代码块容器添加键盘聚焦能力，方便键盘用户横向滚动阅读长代码
    for (const block of root?.querySelectorAll('.md-editor-code-block') || []) {
      block.tabIndex = 0
      block.setAttribute('aria-label', '代码，可横向滚动')
    }
  }

  return { renderer, sanitize, headingId, onRendered }
}
