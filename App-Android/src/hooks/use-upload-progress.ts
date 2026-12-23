import { useState } from 'react';

export type UploadProgress = { label: string; percentage: number | null };

/**
 * 文件上传状态
 * 记录当前文件与发送进度，请求结束后清空进度。
 */
export function useUploadProgress() {
  const [progress, setProgress] = useState<UploadProgress | null>(null);

  async function trackUpload<T>(label: string, upload: (onProgress: (percentage: number) => void) => Promise<T>) {
    setProgress({ label, percentage: null });
    try {
      return await upload((percentage) => setProgress({ label, percentage }));
    } finally {
      setProgress(null);
    }
  }

  return { progress, trackUpload };
}
