import { apiBaseUrl, nativeSession, observeUpload, parseReply, SessionError } from '@/lib/api-client';

export const audioUploadHint = '音频支持 MP3、WAV、OGG、FLAC、M4A、AAC、Opus，最大 128 MB';

export type AudioMetadata = {
  audioFileId: string;
  parseStatus: 'READY' | 'PARTIAL' | 'EMPTY' | 'UNSUPPORTED' | 'FAILED' | null;
  title: string | null;
  artist: string | null;
  album: string | null;
  durationSeconds: number | null;
  coverUrl: string | null;
  lyricUrl: string | null;
  lyricType: 'lrc' | 'json' | 'txt' | null;
};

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
  usage: string;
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

/** 核对音频来源与可回填的字段，避免把其他文件的标签写进表单。 */
function isAudioMetadata(data: AudioMetadata | null | undefined, fileId: string): data is AudioMetadata {
  return !!data && data.audioFileId === fileId &&
    [null, 'READY', 'PARTIAL', 'EMPTY', 'UNSUPPORTED', 'FAILED'].includes(data.parseStatus) &&
    [data.title, data.artist, data.album, data.coverUrl, data.lyricUrl].every(
      (value) => value === null || typeof value === 'string',
    ) &&
    (data.durationSeconds === null || Number.isInteger(data.durationSeconds)) &&
    (data.lyricUrl === null ? data.lyricType === null : ['lrc', 'json', 'txt'].includes(data.lyricType ?? ''));
}

/** 查询缓存，重新解析时携带上次读取的版本。 */
async function requestMetadata(generation: string, fileId: string, revision?: string) {
  if (!isValidId(fileId) || (revision !== undefined && !revision.trim())) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const path = `/files/${fileId}/audio-metadata`;
  const raw = await nativeSession().adminRequest(
    apiBaseUrl, generation, revision ? 'POST' : 'GET', revision ? path + '/reparse' : path, null, revision ?? null,
  );
  const result = parseReply<AudioMetadata>(raw);
  if (!result.revision || !isAudioMetadata(result.data, fileId)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { data: result.data, revision: result.revision };
}

export function readAudioMetadata(generation: string, fileId: string) {
  return requestMetadata(generation, fileId);
}

export async function reparseAudioMetadata(generation: string, fileId: string, revision?: string) {
  const current = revision ?? (await readAudioMetadata(generation, fileId)).revision;
  return requestMetadata(generation, fileId, current);
}

function isValidFile(value: unknown): value is FileItem {
  if (!value || typeof value !== 'object') return false;
  const row = value as Partial<FileItem>;
  return (
    isValidId(row.fileId) &&
    typeof row.originalName === 'string' &&
    typeof row.mimeType === 'string' &&
    typeof row.sizeBytes === 'string' && /^\d+$/.test(row.sizeBytes)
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
  if (!data || typeof data.localUri !== 'string' || typeof data.mimeType !== 'string' ||
      typeof data.sizeBytes !== 'string' || !/^\d+$/.test(data.sizeBytes)) {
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

/** 以整数计算四舍五入后的 KB 或 MB，避免大字节数丢失精度。 */
export function formatFileSize(bytesText: string): string {
  if (typeof bytesText !== 'string' || !/^\d+$/.test(bytesText)) {
    return '—';
  }
  const bytes = BigInt(bytesText);
  if (bytes < 1024n) {
    return bytes + ' B';
  }
  const useKB = bytes < 1024n * 1024n;
  const unit = useKB ? 1024n : 1024n * 1024n;
  const scale = useKB ? 10n : 100n;
  const rounded = (bytes * scale + unit / 2n) / unit;
  const fraction = String(rounded % scale).padStart(useKB ? 1 : 2, '0');
  return String(rounded / scale) + '.' + fraction + (useKB ? ' KB' : ' MB');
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
      if (result.error === 'SESSION_ACCOUNT_CHANGED') throw new SessionError(result.error, undefined, 409);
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
