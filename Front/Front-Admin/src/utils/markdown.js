/**
 * Markdown 与安全预览工具模块 - 提供附件链接鉴权转换、标题锚点生成、XSS 预览白名单配置与阅读代码块增强
 * 与后端 Markdown 渲染规则及目录锚点算法保持一致，供文章编辑器、文章预览和图片预览组件调用
 */
import { apiRoot } from './request.js'

/**
 * 将文章附件的公开或后台链接统一转换为站内后台鉴权路径
 * 正文里的普通站外链接与其他相对地址保持原样不做改写
 *
 * @param {string} value 原始链接地址
 * @returns {string} 规范化后的链接地址
 */
export function adminArticleUrl(value) {
  return value.replace(
    /^(?:https?:\/\/[^/]+)?\/api\/v1\/(?:blog|admin)\/articles\/([1-9]\d*)\/files\/([1-9]\d*)\/content$/,
    apiRoot + '/admin/articles/$1/files/$2/content',
  )
}

/**
 * 生成文章编辑预览阶段使用的图片加载地址
 * 若图片归属于当前正在编辑的文章，直接映射到后台文件原路径，保证正文尚未保存时仍能按文件权限预览
 *
 * @param {string} value 原始图片地址
 * @param {string} articleId 当前编辑文章的主键 ID
 * @returns {string} 适合编辑器预览阶段加载的图片路径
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
 * 校验并规范化图片预览组件的最终加载地址
 * 文章与音乐附件统一转为后台鉴权路径；其余地址仅放行 HTTP/HTTPS 外链与单斜杠开头的站内路径，拦截非法协议与图标键
 *
 * @param {string} src 待预览的原始图片地址
 * @returns {string} 可安全加载的预览地址，非法或不可预览时返回空字符串
 */
export function imagePreviewSource(src) {
  // 1. 去除首尾空白，并将文章与音乐附件地址统一归一化为后台鉴权路径
  const value = (src || '').trim()
  const path = adminArticleUrl(value).replace(
    /^(?:https?:\/\/[^/]+)?\/api\/v1\/blog\/music\/files\/([1-9]\d*)\/content$/,
    apiRoot + '/admin/files/$1/content',
  )
  // 2. 命中后台文件或文章附件路径时直接返回鉴权路径
  if (/^\/api\/v1\/admin\/(?:files\/[1-9]\d*|articles\/[1-9]\d*\/files\/[1-9]\d*)\/content$/.test(path)) {
    return path
  }
  // 3. 其余地址仅允许 HTTP/HTTPS 外链或安全站内绝对路径，拒绝 //、javascript: 及普通图标名称
  return /^https?:\/\//i.test(value) || /^\/(?![/\\])/.test(value) ? value : ''
}

/**
 * 根据标题文本生成基础锚点标识（slug）
 * 与后端锚点算法保持一致：转小写、保留 Unicode 字母/记号/数字与下划线、空白转为连字符，空标题兜底为 section
 *
 * @param {string} text 标题纯文本
 * @returns {string} 标准化后的基础锚点字符串
 */
const headingSlug = (text) =>
  text
    .trim()
    .toLowerCase()
    .replace(/[^\p{L}\p{M}\p{N}_\s-]/gu, '')
    .replace(/\s/g, '-') || 'section'

/**
 * 在当前页面范围内为标题分配不重复的锚点 ID 并记入已用集合
 * 出现同名标题时依次追加 -1、-2 后缀，确保目录跳转与正文标题锚点一一对应
 *
 * @param {string} text 标题纯文本
 * @param {Set<string>} used 当前渲染周期已占用的锚点集合
 * @returns {string} 唯一的标题锚点 ID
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
 * 创建面向后台 Markdown 预览的 XSS 白名单过滤器
 * 在默认安全白名单基础上放行编辑器排版属性、任务列表复选框及折叠按钮静态 SVG，同时剥离脚本与内嵌框架
 *
 * @param {Object} xss xss 过滤库模块对象
 * @returns {Object} 配置完成的 FilterXSS 过滤器实例
 */
export function createPreviewFilter(xss) {
  const whiteList = xss.getDefaultWhiteList()
  // 1. 保留编辑器的排版样式类、同步滚动行号、标题锚点与代码原文属性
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

  // 2. 仅允许代码块折叠图标所需的最小静态 SVG 标签与几何属性，不开放事件与外链引用
  whiteList.svg = ['class', 'xmlns', 'viewbox', 'width', 'height', 'fill', 'stroke',
    'stroke-width', 'stroke-linecap', 'stroke-linejoin']
  whiteList.circle = ['cx', 'cy', 'r']
  whiteList.path = ['d']

  // 3. 构造严格过滤实例，丢弃未列入白名单的标签并彻底移除 script/style/iframe/object 标签体
  return new xss.FilterXSS({
    whiteList,
    stripIgnoreTag: true,
    stripIgnoreTagBody: ['script', 'style', 'iframe', 'object'],
  })
}

/**
 * 增强后端已渲染安全 HTML 中的代码块展示体验
 * 在保留原有正文结构与标题 ID 的前提下，为每个代码块执行语法高亮并包裹可折叠头部与复制按钮
 *
 * @param {HTMLElement} container 已挂载安全 HTML 的正文容器节点
 * @param {Object} highlighter highlight.js 高亮实例
 * @returns {void}
 */
export function enhanceHtml(container, highlighter) {
  const document = container.ownerDocument
  for (const code of container.querySelectorAll('pre > code')) {
    const pre = code.parentElement
    // 1. 先提取未高亮的代码原文用于复制，再仅对已注册语言执行语法高亮
    const source = code.textContent
    const language = [...code.classList].find((name) => name.startsWith('language-'))?.slice(9).toLowerCase()
    if (language && highlighter.getLanguage(language)) {
      code.innerHTML = highlighter.highlight(source, { language, ignoreIllegals: true }).value
    }

    // 2. 用可折叠 details 容器包裹 pre 节点，附带语言标签、一键复制按钮及键盘聚焦支持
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
