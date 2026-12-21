import { apiRoot } from './request.js'

/**
 * 将文章附件转为后台鉴权路径，正文与外部普通链接保持原样。
 * @param {string} value 原始链接
 * @returns {string} 转换后的链接
 */
export function adminArticleUrl(value) {
  return value.replace(
    /^(?:https?:\/\/[^/]+)?\/api\/v1\/(?:blog|admin)\/articles\/([1-9]\d*)\/files\/([1-9]\d*)\/content$/,
    apiRoot + '/admin/articles/$1/files/$2/content',
  )
}

/**
 * 预览当前文章的图片，引用尚未保存时也能按后台文件权限读取原文件。
 * @param {string} value 图片地址
 * @param {string} articleId 当前文章ID
 * @returns {string} 预览地址
 */
export function editorImageUrl(value, articleId) {
  const path = adminArticleUrl(value)
  const attachment = /^\/api\/v1\/admin\/articles\/([1-9]\d*)\/files\/([1-9]\d*)\/content$/.exec(path)
  if (attachment && attachment[1] === articleId) {
    return `${apiRoot}/admin/files/${attachment[2]}/content`
  }
  return path
}

/**
 * 将文章和音乐附件转为后台鉴权路径，保留可直接加载的图片地址。
 * @param {string} src 图片地址
 * @returns {string} 可预览地址或空字符串
 */
export function imagePreviewSource(src) {
  const value = (src || '').trim()
  const path = adminArticleUrl(value).replace(
    /^(?:https?:\/\/[^/]+)?\/api\/v1\/blog\/music\/files\/([1-9]\d*)\/content$/,
    apiRoot + '/admin/files/$1/content',
  )
  if (/^\/api\/v1\/admin\/(?:files\/[1-9]\d*|articles\/[1-9]\d*\/files\/[1-9]\d*)\/content$/.test(path)) {
    return path
  }
  return /^https?:\/\//i.test(value) || /^\/(?![/\\])/.test(value) ? value : ''
}

/**
 * 生成标题锚点，规则与后端一致，空标题使用 section，保留 Unicode 字母和数字。
 * @param {string} text 标题原文
 * @returns {string} 基础锚点
 */
const headingSlug = (text) =>
  text
    .trim()
    .toLowerCase()
    .replace(/[^\p{L}\p{M}\p{N}_\s-]/gu, '')
    .replace(/\s/g, '-') || 'section'

/**
 * 生成不重复的标题id并记入 used 集合，同名标题按顺序增加后缀。
 * @param {string} text 标题原文
 * @param {Set<string>} used 本页已用锚点
 * @returns {string} 未重复的锚点
 */
export const uniqueHeadingId = (text, used) => {
  const base = headingSlug(text)
  let id = base
  let suffix = 0
  while (used.has(id)) {
    id = `${base}-${++suffix}`
  }
  used.add(id)
  return id
}

/**
 * 创建正文预览清理器，保留编辑器所需标记和静态图标。
 * @param {Object} xss HTML过滤模块
 * @returns {Object} 预览过滤器
 */
export function createPreviewFilter(xss) {
  const whiteList = xss.getDefaultWhiteList()
  // 1. 保留编辑器的排版和同步滚动标记，不能直接使用会删掉样式类的默认白名单。
  for (const attributes of Object.values(whiteList)) {
    attributes.push('class', 'data-line')
  }
  for (const tag of ['h1', 'h2', 'h3', 'h4', 'h5', 'h6']) {
    whiteList[tag].push('id')
  }
  whiteList.code.push('language')
  whiteList.pre.push('data-code-source')
  whiteList.span.push('rn-wrapper', 'aria-hidden', 'data-tips', 'data-is-icon')
  whiteList.input = ['type', 'checked', 'disabled', 'class']
  // 2. 只允许折叠图标用到的静态 SVG，不开放事件、外链或嵌入内容。
  whiteList.svg = ['class', 'xmlns', 'viewbox', 'width', 'height', 'fill', 'stroke',
    'stroke-width', 'stroke-linecap', 'stroke-linejoin']
  whiteList.circle = ['cx', 'cy', 'r']
  whiteList.path = ['d']

  return new xss.FilterXSS({
    whiteList,
    stripIgnoreTag: true,
    stripIgnoreTagBody: ['script', 'style', 'iframe', 'object'],
  })
}

/**
 * 增强后端安全 HTML 的代码展示，保留正文和标题id。
 * @param {HTMLElement} container 正文容器
 * @param {Object} highlighter 代码高亮器
 * @returns {void}
 */
export function enhanceHtml(container, highlighter) {
  const document = container.ownerDocument
  for (const code of container.querySelectorAll('pre > code')) {
    const pre = code.parentElement
    // 1. 保留原文供复制，只高亮已注册的语言。
    const source = code.textContent
    const language = [...code.classList].find((name) => name.startsWith('language-'))?.slice(9).toLowerCase()
    if (language && highlighter.getLanguage(language)) {
      code.innerHTML = highlighter.highlight(source, { language, ignoreIllegals: true }).value
    }

    // 2. 用可折叠容器包装代码，给复制按钮提供独立操作。
    const block = document.createElement('details')
    block.className = 'reading-code'
    block.open = true
    const summary = document.createElement('summary')
    summary.setAttribute('aria-label', `${language || '纯文本'}代码，展开或收起`)
    const label = document.createElement('span')
    label.className = 'reading-code-language'
    label.textContent = language || '纯文本'
    const copy = document.createElement('button')
    copy.type = 'button'
    copy.className = 'reading-code-copy'
    copy.textContent = '复制'
    copy.setAttribute('aria-label', `复制${language || '纯文本'}代码`)
    copy.setAttribute('aria-live', 'polite')
    copy.addEventListener('click', async (event) => {
      event.preventDefault()
      event.stopPropagation()
      try {
        await navigator.clipboard.writeText(source)
        copy.textContent = '已复制'
      } catch {
        copy.textContent = '复制失败，请手动选择'
      }
    })
    summary.append(label, copy)
    pre.tabIndex = 0
    pre.setAttribute('aria-label', `${language || '纯文本'}代码`)
    pre.replaceWith(block)
    block.append(summary, pre)
  }
}
