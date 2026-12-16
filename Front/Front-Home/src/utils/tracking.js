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
 * 整理主页浏览记录，去除路径和来源中的查询参数与片段。
 * @param {string} fingerprint 访客标识
 * @param {string} pagePath 站内路径
 * @param {string} pageTitle 页面标题
 * @param {string} referer 浏览器提供的来源地址
 * @returns {{fingerprint: string, siteCode: string, pagePath: string, pageTitle: string|null, referer: string|null, articleId: null}} 主页浏览记录
 */
export function createPageView(fingerprint, pagePath, pageTitle, referer) {
  let cleanReferer = null
  try {
    const url = new URL(referer)
    if (['http:', 'https:'].includes(url.protocol)) {
      cleanReferer = `${url.origin}${url.pathname}`
    }
  } catch {
    // 无来源或非 HTTP(S) 来源按 null 上报。
  }

  return {
    fingerprint,
    siteCode: 'home',
    pagePath: pagePath.split(/[?#]/, 1)[0],
    pageTitle: Array.from(pageTitle).slice(0, 200).join('') || null,
    referer: cleanReferer,
    articleId: null
  }
}
