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
