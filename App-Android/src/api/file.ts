import { apiBaseUrl, nativeSession, observeUpload, parseReply, SessionError } from '@/lib/api-client';

export const audioUploadHint = '音频支持 MP3、WAV、OGG、FLAC、M4A、AAC、Opus，最大 128 MB';

export type FileItem = {
  fileId: string;
  uploaderId: string;
  originalName: string;
  storedName: string;
  mimeType: string;
  sizeBytes: string;
  storageType: string;
  createTime?: string;
  previewUrl?: string | null;
  publicImage: boolean;
  usage: string | null;
  usages: string[];
};

export type FilePage = {
  page: number;
  pageSize: number;
  total: string;
  totalPages: string;
  records: FileItem[];
};

export type PickedAdminFile = {
  uri: string;
  name: string;
  mimeType: string | null;
  sizeBytes: string | null;
};

export type DownloadedAdminFile = {
  localUri: string;
  mimeType: string;
  sizeBytes: string;
  textPreview: string | null;
};

export type BatchFileResultItem = {
  id: string;
  httpStatus: number;
  code: string;
  msg: string;
};

const ID_PATTERN = /^[1-9]\d{0,18}$/;

function isValidId(value: unknown): value is string {
  return typeof value === 'string' && ID_PATTERN.test(value);
}

function isValidFile(value: unknown): value is FileItem {
  if (!value || typeof value !== 'object') return false;
  const row = value as Partial<FileItem>;
  return (
    isValidId(row.fileId) &&
    typeof row.originalName === 'string' &&
    typeof row.mimeType === 'string' &&
    typeof row.sizeBytes === 'string'
  );
}

/** 分页查询文件元数据，支持关键词、MIME 和上传者筛选。 */
export async function readFiles(
  generation: string,
  params: { page: number; pageSize?: number; keyword?: string; mimeType?: string; uploaderId?: string },
): Promise<FilePage> {
  const query = new URLSearchParams({
    page: String(params.page),
    pageSize: String(params.pageSize ?? 20),
  });
  if (params.keyword?.trim()) query.set('keyword', params.keyword.trim());
  if (params.mimeType?.trim()) query.set('mimeType', params.mimeType.trim());
  if (params.uploaderId?.trim()) query.set('uploaderId', params.uploaderId.trim());

  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', `/files?${query.toString()}`, null, null);
  const { data } = parseReply<FilePage>(raw);
  if (!data || !Array.isArray(data.records) || !data.records.every(isValidFile)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 查询单个文件元数据与引用信息。 */
export async function readFileDetail(generation: string, fileId: string): Promise<FileItem> {
  if (!isValidId(fileId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', `/files/${fileId}`, null, null);
  const { data } = parseReply<FileItem>(raw);
  if (!isValidFile(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 打开系统文档选择器选取文件。 */
export async function pickAdminFile(
  generation: string,
  kind: 'image' | 'audio' | 'lyric' | 'any',
): Promise<PickedAdminFile | null> {
  const raw = await nativeSession().pickAdminFile(generation, kind);
  if (!raw) return null;
  return JSON.parse(raw) as PickedAdminFile;
}

/** 上传普通附件（图片、音频、歌词）到 POST /api/v1/admin/files。 */
export async function uploadAttachmentFile(
  generation: string,
  sourceUri: string,
  usage: string | null,
  onProgress: (percentage: number) => void,
): Promise<FileItem> {
  const raw = await observeUpload(
    (session, uploadId) => session.uploadAdminFile(apiBaseUrl, generation, sourceUri, 'file', usage, uploadId),
    onProgress,
  );
  const { data } = parseReply<FileItem>(raw, 201);
  if (!isValidFile(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 上传公开展示图到 POST /api/v1/admin/files/display-images，返回公开访问地址。 */
export async function uploadDisplayImage(
  generation: string,
  sourceUri: string,
  usage: string | null,
  onProgress: (percentage: number) => void,
): Promise<string> {
  const raw = await observeUpload(
    (session, uploadId) => session.uploadAdminFile(apiBaseUrl, generation, sourceUri, 'display-image', usage, uploadId),
    onProgress,
  );
  const { data } = parseReply<string>(raw, 201);
  if (typeof data !== 'string' || !data.trim()) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 按实际 MIME 和大小流式读取后台原文件，不经过三类图片预览分支。 */
export async function downloadAdminFile(generation: string, fileId: string): Promise<DownloadedAdminFile> {
  if (!isValidId(fileId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().downloadAdminFile(apiBaseUrl, generation, fileId);
  const { data } = parseReply<DownloadedAdminFile>(raw);
  if (!data || typeof data.localUri !== 'string' || typeof data.mimeType !== 'string') {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 批量删除文件，服务端逐项返回每条成功或受引用失败结果。 */
export async function batchDeleteFiles(
  generation: string,
  ids: readonly string[],
): Promise<BatchFileResultItem[]> {
  const unique = Array.from(new Set(ids));
  if (unique.length === 0 || unique.length > 100 || !unique.every(isValidId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/files/batch-delete',
    JSON.stringify({ ids: unique }),
    null,
  );
  const { data } = parseReply<{ results?: BatchFileResultItem[] }>(raw);
  if (!data || !Array.isArray(data.results)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data.results;
}

/** 格式化文件字节数，便于界面展示。 */
export function formatFileSize(bytesText: string | number | null | undefined): string {
  const value = typeof bytesText === 'number' ? bytesText : Number(bytesText ?? 0);
  if (!Number.isFinite(value) || value < 0) return '0 B';
  if (value < 1024) return `${Math.round(value)} B`;
  if (value < 1024 * 1024) return `${(value / 1024).toFixed(1)} KB`;
  return `${(value / (1024 * 1024)).toFixed(2)} MB`;
}

/** 将图片保存到系统相册（Pictures/DriftingLeaves）。 */
export async function saveImageToGallery(
  imageUrl: string,
  filename?: string,
  generation?: string,
): Promise<{ saved: boolean; message?: string }> {
  const raw = await nativeSession().saveImageToGallery(imageUrl, filename ?? null, generation ?? null);
  return JSON.parse(raw) as { saved: boolean; message?: string };
}

type AudioEnded = (error?: string | null) => void;
let audioSequence = 0;

/** 先监听播放结束，再发起试听，避免短音频结束或切歌时误更新其他曲目。 */
async function startAudio(play: (requestId: string) => Promise<string>, onEnded: AudioEnded) {
  const requestId = String(++audioSequence);
  let ended = false;
  const subscription = nativeSession().addListener('onAudioEnded', (event) => {
    if (event.requestId !== requestId) return;
    ended = true;
    subscription.remove();
    onEnded(event.error);
  });
  try {
    const result = JSON.parse(await play(requestId)) as { playing: boolean; error?: string };
    if (!result.playing) {
      if (result.error === 'SESSION_ACCOUNT_CHANGED') throw new SessionError(result.error);
      subscription.remove();
    }
    return { ...result, playing: result.playing && !ended };
  } catch (failure) {
    subscription.remove();
    throw failure;
  }
}

/** 仅传递文件 ID，由原生层使用当前站点和登录凭据试听。 */
export function playAdminFileAudio(fileId: string, generation: string, onEnded: AudioEnded) {
  if (!isValidId(fileId)) throw new SessionError('VALIDATION_ERROR');
  return startAudio((id) => nativeSession().playAdminFileAudio(fileId, generation, id), onEnded);
}

/** 播放本地缓存或外部音频地址，不发送后台凭据。 */
export function playNativeAudio(source: string, generation: string, onEnded: AudioEnded) {
  return startAudio((id) => nativeSession().playAudio(source, generation, id), onEnded);
}

/** 区分试听超时和播放失败，主动停止不显示错误。 */
export function audioErrorText(error?: string | null) {
  if (!error || error === 'AUDIO_CANCELLED') return '';
  if (error === 'AUDIO_TIMEOUT') return '音频缓冲超时，请检查网络后重试';
  return '试听失败，请检查网络、访问权限或音频格式';
}

/** 停止当前原生音频播放。 */
export async function stopNativeAudio(): Promise<void> {
  await nativeSession().stopAudio();
}
