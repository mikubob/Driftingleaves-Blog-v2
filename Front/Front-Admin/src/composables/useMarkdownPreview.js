/**
 * Markdown 预览与编辑器配置组合式函数模块 - 统一管理后台 Markdown 排版主题、XSS 安全清洗、私密图片鉴权加载与代码块交互
 * 初始化 md-editor-v3 本地代码高亮与渲染规则，并向文章编辑页和文章预览弹窗提供安全渲染能力
 */
import { apiRoot } from '../utils/request.js'
import { nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { config } from 'md-editor-v3'
import highlighter from 'highlight.js/lib/common'
import xss from 'xss'
import { createPreviewFilter, uniqueHeadingId } from '../utils/markdown.js'
import 'md-editor-v3/lib/style.css'
import '../assets/styles/markdown.scss'

/**
 * 编辑器与预览器允许切换的排版主题白名单
 */
export const previewThemes = ['default', 'github', 'vuepress', 'mk-cute', 'smart-blue', 'cyanosis']

/**
 * 后台预览专用的 XSS 过滤器实例，保留排版类名与静态折叠图标
 */
const filter = createPreviewFilter(xss)

// 统一配置 md-editor-v3：使用本地 highlight.js 资源，关闭软换行与删除线以与后端 CommonMark 渲染规则保持一致
config({
  editorExtensions: { highlight: { instance: highlighter } },
  markdownItConfig(md) {
    md.set({ html: true, breaks: false, linkify: true })
    md.disable(['strikethrough'])
    // 内置高亮渲染会裁掉代码首尾换行，这里额外把原始代码存入 data-code-source 供复制按钮读取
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
 * 创建与浏览器本地存储双向同步的排版主题偏好
 * 模块级监听随页面生命周期存活，关闭预览弹窗后切换过的主题仍会保持持久化
 *
 * @param {string} key 本地存储键名
 * @returns {import('vue').Ref<string>} 响应式排版主题名称
 */
function storedPreference(key) {
  // 1. 尝试从本地存储读取历史主题，读取失败或不在白名单时默认回退为 github
  let stored
  try {
    stored = localStorage.getItem(key)
  } catch {
    // 浏览器禁用存储时仍允许本页切换。
  }
  const preference = ref(previewThemes.includes(stored) ? stored : 'github')

  // 2. 监听主题变化并写回本地存储
  watch(preference, value => {
    try {
      localStorage.setItem(key, value)
    } catch {
      // 浏览器禁用存储时只保留本页偏好。
    }
  })
  return preference
}

/** 作者编辑模式使用的本地排版主题偏好 */
const authorTheme = storedPreference('dl-author-markdown-theme')
/** 读者阅读预览模式使用的本地排版主题偏好 */
const readerTheme = storedPreference('dl-reader-markdown-theme')

/**
 * 按当前视角返回对应的 Markdown 排版主题偏好
 * 作者与读者偏好分别保存在本地，不会写入文章内容本身
 *
 * @param {'author'|'reader'|string} role 视角标识（author 为写作预览，其余为阅读预览）
 * @returns {import('vue').Ref<string>} 对应视角的响应式排版主题
 */
export function useMarkdownPreferences(role) {
  return role === 'author' ? authorTheme : readerTheme
}

/**
 * 管理 Markdown 预览的安全清洗、受保护图片缓存加载与代码块交互增强
 * 按后端接口路径缓存私密图片 ObjectURL 并在图片移出或组件卸载时回收，避免编辑正文时反复拉取或泄漏内存
 *
 * @param {import('vue').Ref<string>} source 响应式 Markdown 正文
 * @param {(url: string) => string} mapUrl 正文内图片与超链接的地址转换函数
 * @param {((url: string, signal: AbortSignal) => Promise<string>)|null} loadImage 读取后台私密图片并返回 ObjectURL 的异步函数
 * @param {import('vue').Ref<any>|null} [resetKey=null] 变化时强制清空图片缓存并重渲染的响应式标识（如草稿首次保存后的文章 ID）
 * @returns {{ renderer: import('vue').Ref<any>, error: import('vue').Ref<string>, sanitize: (html: string) => string, headingId: Function, onRendered: () => Promise<void> }} 预览器引用、加载错误及渲染钩子集合
 */
export function useMarkdownRendering(source, mapUrl, loadImage, resetKey = null) {
  /** md-editor-v3 预览组件实例引用 */
  const renderer = ref(null)
  /** 私密图片加载失败时的提示文案 */
  const error = ref('')
  // 按后端路径缓存每张私密图片的加载状态与 ObjectURL，避免编辑正文时反复重新拉取。
  const images = new Map()
  /** 目录生成阶段已使用的标题锚点集合 */
  const usedHeadings = new Set()

  /**
   * 按正文出现顺序为标题分配唯一锚点 ID
   * 每轮重新渲染从第 1 个标题开始清空去重集合，保证目录与正文锚点完全一致
   *
   * @param {{ text: string, index: number }} heading 当前标题文本与从 1 开始的序号
   * @returns {string} 唯一标题锚点 ID
   */
  function headingId({ text, index }) {
    if (index === 1) {
      usedHeadings.clear()
    }
    return uniqueHeadingId(text, usedHeadings)
  }

  /**
   * 中止单张私密图片的在途请求并释放已生成的临时 ObjectURL
   *
   * @param {{ controller: AbortController, url: string|null, failedAt: number }} entry 图片缓存项
   * @returns {void}
   */
  function releaseImage(entry) {
    entry.controller.abort()
    if (entry.url) {
      URL.revokeObjectURL(entry.url)
    }
  }

  /**
   * 回收全部已缓存的私密图片请求与临时地址
   *
   * @returns {void}
   */
  function cleanup() {
    for (const entry of images.values()) {
      releaseImage(entry)
    }
    images.clear()
  }

  // 监听正文变化：清空旧错误提示；当正文被清空时立即回收全部临时图片资源
  watch(source, (value) => {
    error.value = ''
    if (!value) {
      cleanup()
    }
  }, { flush: 'sync' })

  // 监听重置标识变化：清空缓存并在有正文时触发重渲染以重建鉴权图片链接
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
   * 对编辑器生成的预览 HTML 执行 XSS 过滤、标题锚点对齐及私密图片异步替换
   *
   * @param {string} html Markdown 渲染后的原始 HTML 字符串
   * @returns {string} 清洗并替换图片地址后的安全 HTML 字符串
   */
  function sanitize(html) {
    // 1. 先执行 XSS 白名单过滤，再为全部 h1~h6 标题统一分配去重锚点 ID
    const document = new DOMParser().parseFromString(filter.process(html), 'text/html')
    // 原始 HTML 标题也使用相同去重规则，目录与正文都读取最终 id。
    const used = new Set()
    for (const heading of document.querySelectorAll('h1,h2,h3,h4,h5,h6')) {
      heading.id = uniqueHeadingId(heading.textContent, used)
    }

    // 2. 遍历超链接与图片：普通链接补齐安全 rel，后台私密图片按路径走异步鉴权拉取与缓存复用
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

    // 3. 清理正文已不再引用的旧图片缓存，中止过期请求并释放临时 ObjectURL
    for (const [key, entry] of images.entries()) {
      if (!referenced.has(key)) {
        releaseImage(entry)
        images.delete(key)
      }
    }
    return document.body.innerHTML
  }

  /**
   * 预览 DOM 更新完成后，为代码块安装平滑折叠动画、无障碍复制按钮及键盘滚动支持
   *
   * @returns {Promise<void>}
   */
  async function onRendered() {
    await nextTick()
    const root = renderer.value?.$el
    // 快速反向切换时，从代码块当前显示的高度继续动画。
    // 1. 只为尚未绑定事件的代码块安装高度过渡折叠动画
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

    // 2. 为复制按钮补齐无障碍属性与键盘操作，优先复制保留完整换行的原始代码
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

    // 3. 让长代码区域支持键盘聚焦与横向滚动
    for (const block of root?.querySelectorAll('.md-editor-code-block') || []) {
      block.tabIndex = 0
      block.setAttribute('aria-label', '代码，可横向滚动')
    }
  }

  return { renderer, error, sanitize, headingId, onRendered }
}
