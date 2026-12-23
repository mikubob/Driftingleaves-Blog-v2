/**
 * 博客展示与表单工具
 * 处理日期、文章路径、密码校验和讨论数据，计数插值保留大整数精度。
 */

/** 只有动画进度使用浮点数，计数用精确整数插值并返回字符串。 */
export function interpolateCount(from, to, progress) {
  const scale = 1000000n
  const weight = BigInt(Math.round(progress * 1000000))
  const sum = BigInt(from) * (scale - weight) + BigInt(to) * weight
  return ((sum + scale / 2n) / scale).toString()
}

const dateFormatter = new Intl.DateTimeFormat('zh-CN', {
  year: 'numeric', month: '2-digit', day: '2-digit',
})
const dateTimeFormatter = new Intl.DateTimeFormat('zh-CN', {
  year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit',
})

/**
 * 把 UTC 时间显示为本地日期，空值使用占位符。
 * @param {string|null} value UTC时间
 * @returns {string} 本地日期
 */
export function formatDate(value) {
  if (!value) {
    return '—'
  }
  return dateFormatter.format(new Date(value))
}

/**
 * 把 UTC 时间显示为 YYYY-MM-DD 格式的本地日期。
 * @param {string|null} value UTC时间
 * @returns {string} 本地日期
 */
export function formatIsoDate(value) {
  if (!value) {
    return ''
  }
  return dateFormatter.formatToParts(new Date(value))
    .filter(part => part.type !== 'literal')
    .map(part => part.value)
    .join('-')
}

/**
 * 用文章 slug 生成详情路径，对路径中的 slug 做编码。
 * @param {object} article 含别名的文章
 * @returns {string} 文章路径
 */
export function articlePath(article) {
  return `/articles/${encodeURIComponent(article.slug)}`
}

/**
 * 显示时间时把 UTC 转成本地时间，保留日期和分钟。
 * @param {string|null} value UTC时间
 * @returns {string} 本地日期和时间
 */
export function formatDateTime(value) {
  if (!value) {
    return '—'
  }
  return dateTimeFormatter.format(new Date(value))
}

/**
 * 校验密码字符数和 BCrypt 字节限制，不裁剪输入。
 * @param {string} value 原始密码
 * @returns {boolean} 是否符合长度要求
 */
export function validatePassword(value) {
  const length = [...value].length
  return length >= 8 && length <= 64 && new TextEncoder().encode(value).length <= 72
}

/**
 * 整理文章和互动组件使用的展示字段，id和计数保持字符串。
 * @param {object} article 文章记录
 * @returns {object} 文章展示数据
 */
export function articleView(article) {
  return {
    slug: article.slug,
    title: article.title,
    summary: article.summary,
    isTop: article.isTop,
    publishTime: article.publishTime,
    viewCount: article.viewCount,
    commentCount: article.commentCount,
    likeCount: article.likeCount,
    id: article.articleId,
    coverImage: article.coverUrl,
    categoryName: article.category?.categoryName,
    tagNames: article.tags.map((tag) => tag.tagName),
  }
}

/**
 * 整理评论和留言的展示字段，作者已删除时使用占位昵称。
 * @param {object} item 评论或留言记录
 * @returns {object} 互动展示数据
 */
export function discussionView(item) {
  return {
    ...item,
    id: item.commentId || item.messageId,
    nickname: item.author?.nickname || '已删除的用户',
    avatar: item.author?.avatar,
  }
}
