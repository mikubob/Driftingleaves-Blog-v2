import type { AudioMetadata } from '@/api/file';
import type { ManualOrderItem } from '@/components/manual-order-sheet';
import { apiBaseUrl, nativeSession, parseReply, SessionError } from '@/lib/api-client';

export type MusicStatus = 0 | 1;
export type LyricType = 'lrc' | 'json' | 'txt';

const overrideNames = ['TITLE', 'ARTIST', 'ALBUM', 'DURATION', 'COVER', 'LYRIC'] as const;
export type MusicOverride = (typeof overrideNames)[number];

export type MusicItem = {
  musicId: string;
  title: string;
  artist: string | null;
  album: string | null;
  overrideFields: MusicOverride[];
  durationSeconds: number | null;
  coverUrl: string | null;
  audioUrl: string;
  lyricUrl: string | null;
  lyricType: LyricType | null;
  sortOrder: number;
  status: MusicStatus;
  createTime?: string;
  updateTime?: string;
};

export type MusicPage = {
  page: number;
  pageSize: number;
  total: string;
  totalPages: string;
  records: MusicItem[];
};

export type MusicWritePayload = {
  title: string;
  artist: string | null;
  album: string | null;
  overrideFields: MusicOverride[];
  durationSeconds: number | null;
  coverUrl: string | null;
  audioUrl: string;
  lyricUrl: string | null;
  lyricType: LyricType | null;
  sortOrder: number;
};

export type MusicCreatePayload = MusicWritePayload & {
  status: MusicStatus;
};

export type MusicRevisionTarget = { id: string; revision: string };

const ID_PATTERN = /^[1-9]\d{0,18}$/;
const MUSIC_FILE_PATH_PATTERN = /^\/api\/v1\/blog\/music\/files\/([1-9]\d{0,18})\/content$/;

function isValidId(value: unknown): value is string {
  return typeof value === 'string' && ID_PATTERN.test(value);
}

function isValidMusic(value: unknown): value is MusicItem {
  if (!value || typeof value !== 'object') return false;
  const row = value as Partial<MusicItem>;
  return (
    isValidId(row.musicId) &&
    typeof row.title === 'string' &&
    (row.album === null || typeof row.album === 'string') &&
    Array.isArray(row.overrideFields) &&
    row.overrideFields.every((field) => overrideNames.includes(field)) &&
    (row.durationSeconds === null || Number.isInteger(row.durationSeconds)) &&
    typeof row.audioUrl === 'string' &&
    typeof row.sortOrder === 'number' &&
    (row.status === 0 || row.status === 1)
  );
}

/** 从音乐附件路径中提取本站文件 ID，外部直链返回 null。 */
export function extractMusicFileId(url: string | null | undefined): string | null {
  if (!url) return null;
  let path = url.trim();
  const origin = apiBaseUrl.replace(/\/$/, '');
  if (origin && path.startsWith(origin + '/')) {
    path = path.slice(origin.length);
  }
  const match = MUSIC_FILE_PATH_PATTERN.exec(path);
  return match ? match[1] : null;
}

/** 构造本站音乐附件引用路径，保存曲目后由服务端建立文件引用。 */
export function musicFilePath(fileId: string): string {
  return `/api/v1/blog/music/files/${fileId}/content`;
}

/** 分页查询背景音乐列表，支持关键词与展示状态筛选。 */
export async function readMusicList(
  generation: string,
  params: { page: number; pageSize?: number; keyword?: string; status?: MusicStatus | null },
): Promise<MusicPage> {
  const query = new URLSearchParams({
    page: String(params.page),
    pageSize: String(params.pageSize ?? 20),
  });
  if (params.keyword?.trim()) query.set('keyword', params.keyword.trim());
  if (params.status === 0 || params.status === 1) query.set('status', String(params.status));

  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', `/music?${query.toString()}`, null, null);
  const { data } = parseReply<MusicPage>(raw);
  if (!data || !Array.isArray(data.records) || !data.records.every(isValidMusic)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 查询音乐详情及 X-Revision。 */
export async function readMusicDetail(
  generation: string,
  musicId: string,
): Promise<{ music: MusicItem; revision: string }> {
  if (!isValidId(musicId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', `/music/${musicId}`, null, null);
  const { data, revision } = parseReply<MusicItem>(raw);
  if (!isValidMusic(data) || !revision) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { music: data, revision };
}

/** 输入时保留原文，提交时再处理空值和数字。 */
export function musicDraft(music?: MusicItem) {
  return {
    title: music?.title ?? '',
    artist: music?.artist ?? '',
    album: music?.album ?? '',
    duration: String(music?.durationSeconds ?? ''),
    cover: music?.coverUrl ?? '',
    lyric: music?.lyricUrl ?? '',
    lyricType: music?.lyricType ?? null,
    overrideFields: music?.overrideFields ?? [],
  };
}

type MusicDraft = ReturnType<typeof musicDraft>;

/** 手动清空也算覆盖，歌词和格式一起处理。 */
export function editMusicField(draft: MusicDraft, field: MusicOverride, patch: Partial<MusicDraft>) {
  const overrideFields = overrideNames.filter((name) => name === field || draft.overrideFields.includes(name));
  return { ...draft, ...patch, overrideFields };
}

/** 换音频或刷新缓存时只更新自动项，恢复时先移除指定覆盖项。 */
export function applyAudioDefaults(
  draft: MusicDraft,
  metadata: AudioMetadata | null,
  reset?: MusicOverride | 'ALL',
): MusicDraft {
  const overrideFields = draft.overrideFields.filter((name) => reset !== 'ALL' && name !== reset);
  const data = metadata?.parseStatus === 'READY' || metadata?.parseStatus === 'PARTIAL' ? metadata : null;
  return {
    overrideFields,
    title: overrideFields.includes('TITLE') ? draft.title : data?.title ?? '',
    artist: overrideFields.includes('ARTIST') ? draft.artist : data?.artist ?? '',
    album: overrideFields.includes('ALBUM') ? draft.album : data?.album ?? '',
    duration: overrideFields.includes('DURATION') ? draft.duration : String(data?.durationSeconds ?? ''),
    cover: overrideFields.includes('COVER') ? draft.cover : data?.coverUrl ?? '',
    lyric: overrideFields.includes('LYRIC') ? draft.lyric : data?.lyricUrl ?? '',
    lyricType: overrideFields.includes('LYRIC') ? draft.lyricType : data?.lyricType ?? null,
  };
}

/** 保留显式清空的覆盖项，空歌词不提交格式。 */
export function musicPayload(draft: MusicDraft, audioUrl: string, sortOrder: number): MusicWritePayload {
  const lyricUrl = draft.lyric.trim() || null;
  return {
    title: draft.title.trim(),
    artist: draft.artist.trim() || null,
    album: draft.album.trim() || null,
    durationSeconds: draft.duration.trim() ? Number(draft.duration) : null,
    coverUrl: draft.cover.trim() || null,
    audioUrl: audioUrl.trim(),
    lyricUrl,
    lyricType: lyricUrl ? draft.lyricType ?? 'lrc' : null,
    sortOrder,
    overrideFields: draft.overrideFields,
  };
}

/** 创建背景音乐（提交完整资料及初始状态）。 */
export async function createMusic(
  generation: string,
  payload: MusicCreatePayload,
): Promise<{ music: MusicItem; revision: string }> {
  const body = JSON.stringify({
    title: payload.title,
    artist: payload.artist,
    album: payload.album,
    overrideFields: payload.overrideFields,
    durationSeconds: payload.durationSeconds,
    coverUrl: payload.coverUrl,
    audioUrl: payload.audioUrl,
    lyricUrl: payload.lyricUrl,
    lyricType: payload.lyricType,
    sortOrder: payload.sortOrder,
    status: payload.status,
  });
  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'POST', '/music', body, null);
  const { data, revision, location } = parseReply<MusicItem>(raw, 201);
  if (!isValidMusic(data) || !revision) {
    throw new SessionError('INVALID_RESPONSE');
  }
  if (location && location !== `/api/v1/admin/music/${data.musicId}`) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { music: data, revision };
}

/** 更新背景音乐完整资料，携带 If-Revision。 */
export async function updateMusic(
  generation: string,
  musicId: string,
  revision: string,
  payload: MusicWritePayload,
): Promise<{ music: MusicItem; revision: string }> {
  if (!isValidId(musicId) || !revision) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const body = JSON.stringify({
    title: payload.title,
    artist: payload.artist,
    album: payload.album,
    overrideFields: payload.overrideFields,
    durationSeconds: payload.durationSeconds,
    coverUrl: payload.coverUrl,
    audioUrl: payload.audioUrl,
    lyricUrl: payload.lyricUrl,
    lyricType: payload.lyricType,
    sortOrder: payload.sortOrder,
  });
  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'PUT', `/music/${musicId}`, body, revision);
  const { data, revision: nextRevision } = parseReply<MusicItem>(raw);
  if (!isValidMusic(data) || !nextRevision) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { music: data, revision: nextRevision };
}

/** 批量切换音乐展示状态。 */
export async function batchUpdateMusicStatus(
  generation: string,
  items: readonly MusicRevisionTarget[],
  status: MusicStatus,
): Promise<MusicRevisionTarget[]> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/music/batch-status',
    JSON.stringify({ items, status }),
    null,
  );
  const { data } = parseReply<{ items?: MusicRevisionTarget[] }>(raw);
  if (!data || !Array.isArray(data.items)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data.items;
}

/** 批量删除音乐。 */
export async function batchDeleteMusic(generation: string, items: readonly MusicRevisionTarget[]): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/music/batch-delete',
    JSON.stringify({ items }),
    null,
  );
  parseReply(raw);
}

/** 顺序读取所选音乐的最新版本。 */
export async function prepareMusicBatchItems(
  generation: string,
  ids: readonly string[],
  shouldCancel?: () => boolean,
): Promise<MusicRevisionTarget[]> {
  const unique = Array.from(new Set(ids));
  if (unique.length === 0 || unique.length > 100 || !unique.every(isValidId)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const items: MusicRevisionTarget[] = [];
  for (const id of unique) {
    if (shouldCancel?.()) {
      throw new SessionError('ABORTED');
    }
    const { revision } = await readMusicDetail(generation, id);
    items.push({ id, revision });
  }
  return items;
}

/** 读取音乐完整排序列表与 X-Revision。 */
export async function readMusicSortOrder(
  generation: string,
): Promise<{ items: ManualOrderItem[]; revision: string }> {
  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', '/music/sort-order', null, null);
  const { data, revision } = parseReply<ManualOrderItem[]>(raw);
  if (
    !revision ||
    !Array.isArray(data) ||
    !data.every((item) => isValidId(item?.id) && typeof item.label === 'string' && typeof item.sortOrder === 'number')
  ) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { items: data, revision };
}

/** 保存音乐完整顺序与 If-Revision。 */
export async function saveMusicSortOrder(generation: string, ids: string[], revision: string): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/music/sort-order',
    JSON.stringify({ ids }),
    revision,
  );
  parseReply(raw);
}
