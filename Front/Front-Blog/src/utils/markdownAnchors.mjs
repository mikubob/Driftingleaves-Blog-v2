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
    (node) => node.id === id || node.getAttribute('name') === id
  )
}
