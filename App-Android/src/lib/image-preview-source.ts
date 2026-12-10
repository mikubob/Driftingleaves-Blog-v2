/** 补全站内图片地址，外链直接使用。 */
export function resolveImageUrl(value: string | null | undefined, baseUrl: string): string | undefined {
  const url = value?.trim();
  if (!url) return undefined;
  if (/^https?:\/\//i.test(url)) return url;
  if (baseUrl && url.startsWith('/') && !url.startsWith('//')) {
    return `${baseUrl.replace(/\/$/, '')}${url}`;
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
