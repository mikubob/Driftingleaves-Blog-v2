/**
 * 解析预览图片地址
 * 允许站内路径和不含凭据的 HTTP(S) 地址，无效输入由图片组件显示占位。
 */
export function resolveImageUrl(value: string | null | undefined, baseUrl: string): string | undefined {
  const url = value?.trim();
  if (!url || /[\\\p{Cc}]/u.test(url) || url.startsWith('//')) {
    return undefined;
  }
  const local = url.startsWith('/');
  if (local ? !baseUrl : !/^https?:\/\//i.test(url)) {
    return undefined;
  }
  const candidate = local ? baseUrl.replace(/\/$/, '') + url : url;
  try {
    const parsed = new URL(candidate);
    if (['http:', 'https:'].includes(parsed.protocol) && !parsed.username && !parsed.password) {
      return candidate;
    }
  } catch {
    // 地址无效时交给图片组件显示占位，不交给系统解析。
    return undefined;
  }
}

/** 只识别本站的文章、音乐附件链接，外链继续直接预览。 */
export function coverAttachment(url: string | undefined, baseUrl: string, kind: 'article' | 'music') {
  if (!url || !baseUrl) return undefined;
  try {
    const source = new URL(url);
    if (source.origin !== new URL(baseUrl).origin) return undefined;
    const article = /^\/api\/v1\/(?:blog|admin)\/articles\/([1-9]\d{0,18})\/files\/([1-9]\d{0,18})\/content$/.exec(source.pathname);
    const music = /^\/api\/v1\/blog\/music\/files\/([1-9]\d{0,18})\/content$/.exec(source.pathname);
    if (kind === 'article' && article) return { articleId: article[1], fileId: article[2] };
    if (kind === 'music' && music) return { fileId: music[1] };
  } catch {
    return undefined;
  }
}
