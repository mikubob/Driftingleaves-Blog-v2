/**
 * 简历端访问采集辅助模块 - 负责匿名访客标识生成与浏览/取票参数标准化
 * 剥离查询参数与锚点，校验站内路径安全性并按统计协议裁剪标题和来源地址。
 */

/**
 * 简历端站点编码
 * 取票、WebSocket 握手和浏览上报均须归属本站。
 */
export const siteCode = 'cv'

/** 当前页面生命周期内缓存的匿名访客标识。 */
let fingerprint

/**
 * 获取匿名统计标识，浏览器禁用存储时只在本页复用
 *
 * 优先复用内存缓存，其次读取 localStorage 中的合法标识，缺失时生成 32 位随机十六进制标识。
 *
 * @returns {string} 简历访客标识
 */
export function getFingerprint() {
  // 1. 优先复用本页标识，确保浏览记录和在线统计使用同一值
  if (fingerprint) {
    return fingerprint
  }
  // 2. 存储不可用时仍用本页标识，避免把随机数生成异常误认为存储失败
  try {
    const saved = localStorage.getItem('dl-cv-visitor')
    if (/^[A-Za-z0-9-]{16,150}$/.test(saved || '')) {
      fingerprint = saved
      return saved
    }
  } catch {
    // 禁用本地存储时仍可匿名统计
  }

  // 3. 生成新的随机访客标识并尝试持久化到本地存储
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  fingerprint = Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('')
  try {
    localStorage.setItem('dl-cv-visitor', fingerprint)
  } catch {
    // 无法持久化时，心跳与本次浏览仍复用同一标识
  }
  return fingerprint
}

/**
 * 生成浏览和取票共用的匿名访问字段，不携带查询参数、片段或账号信息
 *
 * 剥离 URL 查询串与锚点后解码并拦截路径穿越、非法编码和异常访客标识。
 *
 * @param {{fingerprint: string, pagePath: string}} visit 本次访问
 * @returns {{fingerprint: string, siteCode: string, pagePath: string}} 经校验的基础访问字段
 */
export function createVisit({ fingerprint, pagePath }) {
  // 1. 去掉查询参数与锚点，并尝试对路径进行 URI 解码
  const path = pagePath.split(/[?#]/, 1)[0]
  let decoded
  try {
    decoded = decodeURIComponent(path)
  } catch {
    throw Object.assign(new Error('访问路径编码无效。'), { code: 'VALIDATION_ERROR' })
  }
  // 2. 校验访客标识、站内根路径格式、路径穿越片段与最大长度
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
 * 仅提交浏览记录协议规定的六个字段，本站没有关联文章
 *
 * 对来源地址剥离敏感查询参数并限制长度，对页面标题按字符数安全截断至 200 字以内。
 *
 * @param {{fingerprint: string, pagePath: string, pageTitle: string, referer: string}} visit 本次访问
 * @returns {{fingerprint: string, siteCode: string, pagePath: string, pageTitle: string|null, referer: string|null, articleId: null}} 浏览上报载荷
 */
export function createPageView(visit) {
  // 1. 仅保留合法 HTTP(S) 来源的域名和路径，过长或无法解析时按协议置为 null
  let referer = null
  if (visit.referer) {
    try {
      const url = new URL(visit.referer)
      const source = url.origin + url.pathname
      if (['http:', 'https:'].includes(url.protocol) && Array.from(source).length <= 2048) {
        referer = source
      }
    } catch {
      // 无法解析的来源按协议传 null，保留本次浏览
    }
  }

  // 2. 组装协议规定的六个字段，空白标题按协议传 null
  return {
    ...createVisit(visit),
    pageTitle: Array.from(visit.pageTitle.trim()).slice(0, 200).join('') || null,
    referer,
    articleId: null
  }
}
