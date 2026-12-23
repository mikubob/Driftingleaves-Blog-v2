/**
 * 主页访客识别
 * 取票和浏览上报复用访客标识，按当前页面生成访问数据。
 */

/** 取票、握手和浏览上报必须属于本站。 */
export const siteCode = 'home'

const fingerprints = new WeakMap()

/**
 * 获取随机访客标识，仅用于浏览统计。
 * @param {Window} browser 当前窗口
 * @returns {string} 当前浏览器的访客标识
 */
export function getFingerprint(browser) {
  // 1. 先查本页缓存，再尝试读取已保存的有效标识。
  if (fingerprints.has(browser)) {
    return fingerprints.get(browser)
  }
  const key = 'drifting-leaves-visitor'
  try {
    const saved = browser.localStorage.getItem(key)
    if (/^[A-Za-z0-9-]{16,150}$/.test(saved || '')) {
      fingerprints.set(browser, saved)
      return saved
    }
  } catch {
    // 隐私模式可能禁用持久存储，继续使用当前页面的随机标识。
  }

  // 2. 生成新标识，即使持久化失败也在本页复用。
  const bytes = browser.crypto.getRandomValues(new Uint8Array(16))
  const fingerprint = Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('')
  try {
    browser.localStorage.setItem(key, fingerprint)
  } catch {
    // 存储失败不妨碍公开阅读或当前浏览的采集。
  }
  fingerprints.set(browser, fingerprint)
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
