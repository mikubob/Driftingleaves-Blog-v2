/**
 * 离线文章预览
 * 将编辑器快照渲染为正文，处理代码复制、主题切换和文章插图。
 */
import MarkdownIt from 'markdown-it'
import imageFigures from 'markdown-it-image-figures'
import highlighter from 'highlight.js/lib/common'
import xss from 'xss'

import { uniqueHeadingId } from './markdown-anchors.mjs'
import { createPreviewFilter } from './preview-sanitizer.mjs'

const markdown = new MarkdownIt({ html: true, breaks: false, linkify: true })
  .disable('strikethrough')
  .use(imageFigures, { figcaption: true, classes: 'md-zoom' })
const filter = createPreviewFilter(xss)
const attachmentPath = /^\/api\/v1\/(?:blog|admin)\/articles\/([1-9]\d{0,18})\/files\/([1-9]\d{0,18})\/content$/
const themes = ['default', 'github', 'vuepress', 'mk-cute', 'smart-blue', 'cyanosis']

// 识别列表首段的任务标记，保持与网页相同的复选框和禁用行为。
markdown.core.ruler.after('inline', 'article_tasks', ({ tokens }) => {
  for (let index = 2; index < tokens.length; index++) {
    const token = tokens[index]
    if (token.type !== 'inline' || tokens[index - 1].type !== 'paragraph_open'
      || tokens[index - 2].type !== 'list_item_open') continue
    const first = token.children[0]
    const task = first?.type === 'text' && /^\[([ xX])\] /.exec(first.content)
    if (!task) continue
    first.content = first.content.slice(task[0].length)
    const checkbox = new token.constructor('html_inline', '', 0)
    checkbox.content = `<input type="checkbox" disabled${task[1] === ' ' ? '' : ' checked'}> `
    token.children.unshift(checkbox)
    tokens[index - 2].attrJoin('class', 'task-list-item')
  }
})

// 保留原始代码的换行，代码高亮仅用于展示。
for (const rule of ['fence', 'code_block']) {
  markdown.renderer.rules[rule] = (tokens, index) => {
    const token = tokens[index]
    const requested = token.info.trim().split(/\s+/)[0]
    const language = highlighter.getLanguage(requested) ? requested : ''
    const code = language
      ? highlighter.highlight(token.content, { language, ignoreIllegals: true }).value
      : markdown.utils.escapeHtml(token.content)
    const bytes = new TextEncoder().encode(token.content)
    const source = encodeURIComponent(new TextDecoder('utf-8', { ignoreBOM: true }).decode(bytes))
    return `<details open class="md-editor-code"><summary class="md-editor-code-head">${language || '代码'} <span class="md-editor-copy-button">复制代码</span></summary><pre data-code-source="${source}"><code>${code}</code></pre></details>`
  }
}

const root = document.querySelector('.md-editor-preview')
const outline = document.querySelector('#outline')
const outlineToggle = document.querySelector('#outline-toggle')
const theme = document.querySelector('#theme')
const themeOptions = document.querySelector('#theme-options')
const savedTheme = localStorage.getItem('article-preview-theme')
let activeTheme = themes.includes(savedTheme) ? savedTheme : 'github'

/** 展开当前工具面板，同时收起另一个面板。 */
function setPanel(panel) {
  themeOptions.hidden = panel !== themeOptions
  outline.hidden = panel !== outline
  theme.setAttribute('aria-expanded', String(!themeOptions.hidden))
  outlineToggle.setAttribute('aria-expanded', String(!outline.hidden))
}

theme.onclick = () => setPanel(themeOptions.hidden ? themeOptions : null)
outlineToggle.onclick = () => setPanel(outline.hidden ? outline : null)
for (const name of themes) {
  const option = document.createElement('button')
  option.type = 'button'
  option.value = name
  option.textContent = name
  option.onclick = () => {
    activeTheme = name
    localStorage.setItem('article-preview-theme', activeTheme)
    applyTheme()
    setPanel(null)
    theme.focus()
  }
  themeOptions.append(option)
}
/** 将当前选中的预览主题类应用到正文容器。 */
function applyTheme() {
  root.className = `md-editor-preview ${activeTheme}-theme`
  theme.textContent = `排版 · ${activeTheme}`
  for (const option of themeOptions.children) {
    option.setAttribute('aria-pressed', String(option.value === activeTheme))
  }
}
applyTheme()

/** 把当前编辑缓冲区渲染到本地文档，只给当前文章的附件建立图片请求。 */
window.showArticle = ({ title, body, articleId, site, dark, version }) => {
  // 1. 同步深浅色主题与文章标题，将 Markdown 渲染并清理为安全 HTML。
  document.documentElement.classList.toggle('dark', dark)
  document.querySelector('main').classList.toggle('md-editor-dark', dark)
  const heading = document.querySelector('#article-title')
  heading.hidden = title == null
  heading.textContent = title || '未填写标题'

  const content = document.createElement('template')
  content.innerHTML = filter.process(markdown.render(body))

  // 2. 重写当前文章附件图片为本地拦截地址，并附加失败重试按钮。
  const pictures = new Map()
  for (const image of content.content.querySelectorAll('img')) {
    const source = image.getAttribute('src') || ''
    image.removeAttribute('src')
    const path = site && source.startsWith(site + '/') ? source.slice(site.length) : source
    const match = attachmentPath.exec(path)
    if (!match || match[1] !== articleId) continue
    const fileId = match[2]
    const group = pictures.get(fileId) || []
    group.push(image)
    pictures.set(fileId, group)
  }
  for (const [fileId, images] of pictures) {
    let attempt = 0
    for (const image of images) {
      const retry = document.createElement('button')
      retry.type = 'button'
      retry.textContent = '图片预览失败，重试'
      retry.hidden = true
      image.after(retry)
      image.addEventListener('load', () => { retry.hidden = true })
      image.addEventListener('error', () => { retry.hidden = false })
      retry.onclick = () => {
        attempt++
        for (const pictured of images) pictured.src = `/image/${version}/${fileId}?${attempt}`
      }
      image.src = `/image/${version}/${fileId}?0`
    }
  }

  // 3. 生成标题锚点目录、收口链接属性并绑定代码块复制按钮。
  const used = new Set()
  const toc = document.createDocumentFragment()
  for (const heading of content.content.querySelectorAll('h1,h2,h3,h4,h5,h6')) {
    heading.id = uniqueHeadingId(heading.textContent, used)
    const item = document.createElement('li')
    item.className = `outline-level-${Math.min(Number(heading.tagName[1]), 4)}`
    const link = document.createElement('a')
    link.href = '#' + encodeURIComponent(heading.id)
    link.textContent = heading.textContent
    item.append(link)
    toc.append(item)
  }
  outlineToggle.hidden = !toc.childNodes.length
  if (outlineToggle.hidden && !outline.hidden) setPanel(null)
  outline.querySelector('ul').replaceChildren(toc)
  for (const link of content.content.querySelectorAll('a')) {
    link.removeAttribute('target')
    link.setAttribute('rel', 'nofollow noopener noreferrer')
  }
  for (const copy of content.content.querySelectorAll('.md-editor-copy-button')) {
    const button = document.createElement('button')
    button.type = 'button'
    button.className = copy.className
    button.textContent = copy.textContent
    button.onclick = (event) => {
      event.preventDefault()
      const code = button.closest('details').querySelector('pre')
      if (!code?.dataset.codeSource) return
      // WebView 的剪贴板接口由原生提供。
      try {
        window.ArticleClipboard.copy(decodeURIComponent(code.dataset.codeSource))
        button.textContent = '已复制'
      } catch {
        button.textContent = '复制失败，请手动选择'
      }
    }
    copy.replaceWith(button)
  }
  root.replaceChildren(content.content)
}

document.addEventListener('click', (event) => {
  const link = event.target.closest('a[href^="#"]')
  if (!link) return
  event.preventDefault()
  try {
    const id = decodeURIComponent(link.hash.slice(1))
    if (!id) return
    const target = root.querySelector('#' + CSS.escape(id))
    if (!target) return
    if (outline.contains(link)) {
      setPanel(null)
      target.tabIndex = -1
      target.focus({ preventScroll: true })
    }
    target.scrollIntoView()
  } catch {
    // 忽略无效的锚点编码。
  }
})
