/**
 * 文章正文增强
 * 为标题分配不重复的锚点，并处理文内跳转和图片预览。
 */

/**
 * 生成标题锚点，规则与后端一致，空标题使用 section，保留 Unicode 字母和数字。
 * @param {string} text 标题文字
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
 * @param {string} text 标题文字
 * @param {Set<string>} used 本篇已用锚点
 * @returns {string} 唯一锚点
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
 * 为 HTML 回退内容补齐缺失标题 ID，保留服务端已有 ID 并避开重复。
 * @param {HTMLElement|null} container 正文容器
 * @returns {void}
 */
export const ensureHeadingIds = (container) => {
  if (!container) {
    return
  }
  const used = new Set(
    Array.from(container.querySelectorAll('[id]'), (node) => node.id).filter(Boolean),
  )
  for (const heading of container.querySelectorAll('h1, h2, h3, h4, h5, h6')) {
    if (!heading.id) {
      heading.id = uniqueHeadingId(heading.textContent, used)
    }
  }
}

/**
 * 查找页内锚点，解码后直接比较 id 或 name。无效片段返回 null，未匹配到元素时返回 undefined。
 * @param {HTMLElement|null} container 正文容器
 * @param {string} hash 地址片段
 * @returns {Element|null|undefined} 目标元素或查找失败结果
 */
export const findFragmentTarget = (container, hash) => {
  if (!container || !hash.startsWith('#') || hash === '#') {
    return null
  }
  let id
  try {
    id = decodeURIComponent(hash.slice(1))
  } catch {
    return null
  }
  // 直接比较 ID，避免中文、点和括号被当成 CSS 选择器。
  return Array.from(container.querySelectorAll('[id], a[name]')).find(
    (node) => node.id === id || node.getAttribute('name') === id,
  )
}

/**
 * 创建正文预览清理器，保留编辑器所需标记和静态图标。
 * @param {object} xss 过滤库
 * @returns {object} 预览过滤器
 */
export function createPreviewFilter(xss) {
  const whiteList = xss.getDefaultWhiteList()
  // 不允许正文创建可提交的输入控件或自动播放媒体。
  delete whiteList.area
  delete whiteList.audio
  delete whiteList.video
  // 保留编辑器的排版和同步滚动标记，不能直接使用会删掉样式类的默认白名单。
  for (const attributes of Object.values(whiteList)) {
    attributes.push('class', 'data-line')
  }
  for (const tag of ['h1', 'h2', 'h3', 'h4', 'h5', 'h6']) {
    whiteList[tag].push('id')
  }
  whiteList.code.push('language')
  whiteList.pre.push('data-code-source')
  whiteList.span.push('rn-wrapper', 'aria-hidden', 'data-tips', 'data-is-icon')
  whiteList.input = ['checked', 'class']
  // 只允许折叠图标用到的静态 SVG，不开放事件、外链或嵌入内容。
  whiteList.svg = ['class', 'xmlns', 'viewbox', 'width', 'height', 'fill', 'stroke',
    'stroke-width', 'stroke-linecap', 'stroke-linejoin']
  whiteList.circle = ['cx', 'cy', 'r']
  whiteList.path = ['d']

  return new xss.FilterXSS({
    whiteList,
    onTag(tag, info, options) {
      if (tag === 'input' && !options.isClosing) {
        const checked = /\schecked(?:\s|=|\/?>)/i.test(info) ? ' checked' : ''
        return '<input type="checkbox" disabled' + checked + '>'
      }
    },
    onTagAttr(tag, name, value) {
      if (name !== 'href' && name !== 'src') {
        return
      }
      // 在交给 DOMParser 前拒绝私密资源及非网页协议，避免提前发起请求。
      try {
        const url = new URL(xss.friendlyAttrValue(value), 'https://local.invalid')
        const allowed = ['http:', 'https:'].includes(url.protocol)
          || (tag === 'a' && url.protocol === 'mailto:')
        if (!allowed || url.username || url.password || /^\/api\/v1\/admin(?:\/|$)/i.test(decodeURIComponent(url.pathname))) {
          return ''
        }
      } catch {
        return ''
      }
    },
    stripIgnoreTag: true,
    stripIgnoreTagBody: ['script', 'style', 'iframe', 'object'],
  })
}

/**
 * 增强后端安全 HTML 的代码展示，保留正文和标题id。
 * @param {HTMLElement} container 正文容器
 * @param {object} [highlighter] 代码高亮器
 * @returns {void}
 */
export function enhanceHtml(container, highlighter) {
  const document = container.ownerDocument
  for (const code of container.querySelectorAll('pre > code')) {
    const pre = code.parentElement
    const source = code.textContent
    const language = [...code.classList].find((name) => name.startsWith('language-'))?.slice(9).toLowerCase()
    if (language && highlighter?.getLanguage(language)) {
      code.innerHTML = highlighter.highlight(source, { language, ignoreIllegals: true }).value
    }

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
