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
