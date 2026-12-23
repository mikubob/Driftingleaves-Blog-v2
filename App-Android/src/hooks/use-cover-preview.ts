import { useEffect, useState } from 'react';

import { downloadAdminFile } from '@/api/file';
import { apiBaseUrl, isSessionEnded } from '@/lib/api-client';
import { coverAttachment, resolveImageUrl } from '@/lib/image-preview-source';

type Options = {
  value?: string | null;
  kind: 'article' | 'music';
  generation: string;
  localImages?: Record<string, string>;
  onSessionError: (error: unknown) => void;
};

/**
 * 封面预览
 * 按当前会话读取受保护的附件，普通图片沿用原地址。
 */
export function useCoverPreview({ value, kind, generation, localImages, onSessionError }: Options) {
  const url = resolveImageUrl(value, apiBaseUrl);
  const attachment = coverAttachment(url, apiBaseUrl, kind);
  const fileId = attachment?.fileId;
  const articleId = attachment?.articleId;
  const localUri = articleId && fileId ? localImages?.[fileId] : undefined;
  const key = fileId && !localUri ? `${generation}:${articleId ?? ''}:${fileId}` : undefined;
  const [result, setResult] = useState<{ key: string; uri?: string; failed?: boolean }>();

  useEffect(() => {
    if (!key || !fileId) return;
    let current = true;
    void downloadAdminFile(generation, fileId).then(
      (file) => {
        if (!current) return;
        setResult(file.mimeType.startsWith('image/') ? { key, uri: file.localUri } : { key, failed: true });
      },
      (error: unknown) => {
        if (!current) return;
        if (isSessionEnded(error)) {
          onSessionError(error);
          setResult({ key, failed: true });
        } else {
          // 没有后台文件权限时，仍可以通过博客接口查看已公开的封面。
          setResult({ key });
        }
      },
    );
    return () => { current = false; };
  }, [fileId, generation, key, onSessionError]);

  if (!key) return { uri: localUri ?? url };
  if (result?.key !== key) return { loading: true };
  if (result.uri || result.failed) return { uri: result.uri, failed: result.failed };
  return { uri: url?.replace('/api/v1/admin/articles/', '/api/v1/blog/articles/') };
}
