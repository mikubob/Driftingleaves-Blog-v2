/** 取票、握手和浏览上报必须属于本站。 */
export const siteCode = 'cv'

let fingerprint

/**
 * 获取匿名统计标识，浏览器禁用存储时只在本页复用。
 * @returns {string} 简历访客标识
 */
export function getFingerprint() {
  // 1. 优先复用本页标识，确保浏览记录和在线统计使用同一值。
  if (fingerprint) {
    return fingerprint
  }
  // 2. 存储不可用时仍用本页标识，避免把随机数生成异常误认为存储失败。
  try {
    const saved = localStorage.getItem('dl-cv-visitor')
    if (/^[A-Za-z0-9-]{16,150}$/.test(saved || '')) {
      fingerprint = saved
      return saved
    }
  } catch {
    // 禁用本地存储时仍可匿名统计。
  }

  const bytes = crypto.getRandomValues(new Uint8Array(16))
  fingerprint = Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('')
  try {
    localStorage.setItem('dl-cv-visitor', fingerprint)
  } catch {
    // 无法持久化时，心跳与本次浏览仍复用同一标识。
  }
  return fingerprint
}

/**
 * 生成浏览和取票共用的匿名访问字段，不携带查询参数、片段或账号信息。
 * @param {{fingerprint: string, pagePath: string}} visit 本次访问
 */
export function createVisit({ fingerprint, pagePath }) {
  const path = pagePath.split(/[?#]/, 1)[0]
  let decoded
  try {
    decoded = decodeURIComponent(path)
  } catch {
    throw Object.assign(new Error('访问路径编码无效。'), { code: 'VALIDATION_ERROR' })
  }
  if (
    typeof fingerprint !== 'string' ||
    !/^[A-Za-z0-9-]{16,150}$/.test(fingerprint) ||
    !path.startsWith('/') ||
    decoded.includes('//') ||
    /[\\%?#\p{Cc}]/u.test(decoded) ||
    decoded.split('/').some((part) => part === '.' || part === '..') ||
    Array.from(path).length > 2048
  ) {
    throw Object.assign(new Error('访问统计参数无效。'), { code: 'VALIDATION_ERROR' })
  }
  return { fingerprint, siteCode, pagePath: path }
}

/**
 * 仅提交浏览记录协议规定的六个字段，本站没有关联文章。
 * @param {{fingerprint: string, pagePath: string, pageTitle: string, referer: string}} visit 本次访问
 */
export function createPageView(visit) {
  let referer = null
  if (visit.referer) {
    try {
      const url = new URL(visit.referer)
      const source = url.origin + url.pathname
      if (['http:', 'https:'].includes(url.protocol) && Array.from(source).length <= 2048) {
        referer = source
      }
    } catch {
      // 无法解析的来源按协议传 null，保留本次浏览。
    }
  }

  return {
    ...createVisit(visit),
    pageTitle: Array.from(visit.pageTitle.trim()).slice(0, 200).join('') || null,
    referer,
    articleId: null
  }
}
