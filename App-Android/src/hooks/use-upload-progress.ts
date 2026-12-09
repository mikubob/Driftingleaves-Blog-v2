import { useState } from 'react';

export type UploadProgress = { label: string; percentage: number | null };

/** 在上传期间记录当前文件和进度，请求结束后清除。 */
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
