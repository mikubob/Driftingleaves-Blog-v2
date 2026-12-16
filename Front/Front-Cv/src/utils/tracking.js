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
  // 2. 校验本地标识，缺失或格式错误时重新生成。
  try {
    fingerprint = localStorage.getItem('dl-cv-visitor')
    if (!/^[A-Za-z0-9-]{16,150}$/.test(fingerprint || '')) {
      fingerprint = crypto.randomUUID()
      localStorage.setItem('dl-cv-visitor', fingerprint)
    }
  } catch {
    fingerprint = crypto.randomUUID()
  }
  return fingerprint
}

/**
 * 组装简历浏览记录，去除路径和来源的查询参数与片段。
 * @param {string} visitorFingerprint 访客标识
 * @param {string} pagePath 当前页面路径
 * @param {string} pageTitle 页面标题
 * @param {string} referer 来源地址
 * @returns {object} 可提交的浏览记录
 */
export function createPageView(visitorFingerprint, pagePath, pageTitle, referer) {
  // 1. 仅保留 HTTP(S) 来源的站点和路径。
  let cleanReferer = null
  try {
    const url = new URL(referer)
    if (['http:', 'https:'].includes(url.protocol)) {
      cleanReferer = `${url.origin}${url.pathname}`
    }
  } catch {
    // 无来源或非 HTTP(S) 来源按 null 上报。
  }

  // 2. 清理当前路径并按 Unicode 码点截取最多 200 个标题字符。
  return {
    fingerprint: visitorFingerprint,
    siteCode: 'cv',
    pagePath: pagePath.split(/[?#]/, 1)[0],
    pageTitle:
      Array.from(pageTitle || '')
        .slice(0, 200)
        .join('') || null,
    referer: cleanReferer,
    articleId: null
  }
}
