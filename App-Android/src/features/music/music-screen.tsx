import { HeaderBackButton } from '@/components/admin-navigation-bar';
import { ActionRow } from '@/components/action-row';
import { router, useFocusEffect } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Pressable, StyleSheet, TextInput, View } from 'react-native';

import {
  audioUploadHint,
  type AudioMetadata,
  readAudioMetadata,
  reparseAudioMetadata,
  audioErrorText,
  playAdminFileAudio,
  pickAdminFile,
  playNativeAudio,
  stopNativeAudio,
  uploadAttachmentFile,
  uploadDisplayImage,
} from '@/api/file';
import {
  batchDeleteMusic,
  batchUpdateMusicStatus,
  createMusic,
  extractMusicFileId,
  musicFilePath,
  musicPayload,
  applyAudioDefaults,
  editMusicField,
  musicDraft,
  type MusicOverride,
  prepareMusicBatchItems,
  readMusicDetail,
  readMusicList,
  readMusicSortOrder,
  saveMusicSortOrder,
  updateMusic,
  type LyricType,
  type MusicItem,
  type MusicStatus,
} from '@/api/music';
import { AdminBadge } from '@/components/admin-badge';
import { AdminScreen } from '@/components/admin-screen';
import { BottomSheet } from '@/components/bottom-sheet';
import { DetailCard, DetailRow } from '@/components/detail-card';
import { FilterDrawer, FilterOptionGroup } from '@/components/filter-drawer';
import { ImageUploadField } from '@/components/image-upload-field';
import { ManualOrderSheet } from '@/components/manual-order-sheet';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ResourceEmptyCard, ResourceErrorCard, ResourceListSkeleton, type ResourcePageError } from '@/components/resource-state-view';
import { SelectionBar, SelectionCheckbox, selectionCardStyle, type SelectionAction } from '@/components/selection-bar';
import { ThemedText } from '@/components/themed-text';
import { ToolbarButton } from '@/components/toolbar-button';
import { ToastPill, type ToastTone } from '@/components/toast-pill';
import { DASHBOARD_HREF } from '@/constants/routes';
import { cardShadow, Radii } from '@/constants/theme';
import { useCoverPreview } from '@/hooks/use-cover-preview';
import { useTheme } from '@/hooks/use-theme';
import { useUploadProgress } from '@/hooks/use-upload-progress';
import { FileUploadProgress } from '@/components/file-upload-progress';
import { isSessionEnded, SessionError, sessionErrorText } from '@/lib/api-client';
import { canBrowseMusic, hasAllScope, hasPermission, useSession } from '@/session/session';

/** 根据歌词文件名后缀推断歌词格式，默认回退为 lrc。 */
function inferLyricType(name: string): LyricType {
  const lower = name.toLowerCase();
  if (lower.endsWith('.json')) return 'json';
  if (lower.endsWith('.txt')) return 'txt';
  return 'lrc';
}

/** 音乐管理页面，提供曲目检索筛选、音频试听、新建编辑、文件上传、排序及批量操作。 */
export default function MusicScreen() {
  const colors = useTheme();
  const isDark = colors.isDark;
  const { state, restore } = useSession();
  const account = state.phase === 'ready' && canBrowseMusic(state.account) ? state.account : undefined;
  const generation = account?.generation;

  const canCreate = !!account && hasAllScope(account, 'blog:music:create');
  const canUpdate = !!account && hasAllScope(account, 'blog:music:update');
  const canDelete = !!account && hasAllScope(account, 'blog:music:delete');
  const canQueryFiles = !!account && hasPermission(account, 'blog:file:query');
  const canUpload = canQueryFiles && hasPermission(account, 'blog:file:upload');

  const [search, setSearch] = useState('');
  const [searchFocused, setSearchFocused] = useState(false);
  const [keyword, setKeyword] = useState('');
  const [statusFilter, setStatusFilter] = useState<MusicStatus | null>(null);

  const [filterOpen, setFilterOpen] = useState(false);
  const [draftStatus, setDraftStatus] = useState<MusicStatus | null>(null);

  const [rows, setRows] = useState<MusicItem[]>([]);
  const [total, setTotal] = useState('0');
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<ResourcePageError>();

  const [selecting, setSelecting] = useState(false);
  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const [batchBusy, setBatchBusy] = useState(false);
  const [confirmDeleteIds, setConfirmDeleteIds] = useState<string[] | null>(null);
  const [orderOpen, setOrderOpen] = useState(false);

  const [playingKey, setPlayingKey] = useState<string | null>(null);
  const [audioBusyKey, setAudioBusyKey] = useState<string | null>(null);

  const [detailId, setDetailId] = useState<string | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detailError, setDetailError] = useState('');
  const [detailData, setDetailData] = useState<{ music: MusicItem; revision: string } | null>(null);

  const [editorMode, setEditorMode] = useState<'create' | 'edit' | null>(null);
  const [original, setOriginal] = useState<MusicItem | null>(null);
  const editId = original?.musicId;
  const [editRevision, setEditRevision] = useState<string | null>(null);
  const [draft, setDraft] = useState(() => musicDraft());
  const [audioInput, setAudioInput] = useState('');
  const [metadata, setMetadata] = useState<AudioMetadata | null>(null);
  const [metadataRevision, setMetadataRevision] = useState<string>();
  const [metadataBusy, setMetadataBusy] = useState(false);
  const [metadataError, setMetadataError] = useState('');
  const [filenameTitle, setFilenameTitle] = useState('');
  const metadataRequest = useRef(0);
  const audioFileId = extractMusicFileId(audioInput);
  const titleFallback = draft.overrideFields.includes('TITLE') ? '' : filenameTitle;
  const metadataStatus = metadata?.parseStatus ? parseLabels[metadata.parseStatus] : '暂无解析记录';
  const [sortInput, setSortInput] = useState('0');
  const [statusInput, setStatusInput] = useState<MusicStatus>(1);
  const [uploadingField, setUploadingField] = useState<'audio' | 'lyric' | 'cover' | null>(null);
  const { progress, trackUpload } = useUploadProgress();
  const [formError, setFormError] = useState('');
  const [formConflict, setFormConflict] = useState(false);
  const [saving, setSaving] = useState(false);
  const restoreCoverSession = useCallback(() => { void restore(); }, [restore]);
  const cover = useCoverPreview({
    value: editorMode && generation ? draft.cover : undefined,
    kind: 'music',
    generation: generation ?? '',
    onSessionError: restoreCoverSession,
  });

  const [notice, setNotice] = useState<{ text: string; tone: ToastTone }>();

  const requestNumber = useRef(0);
  const detailRequest = useRef(0);
  const auditionRequest = useRef(0);
  const paging = useRef(false);

  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(() => setNotice(undefined), 3800);
    return () => clearTimeout(timer);
  }, [notice]);

  const canAnyBatch = canUpdate || canDelete;
  const activeSelecting = canAnyBatch && selecting;

  /** 按当前关键词与状态筛选条件分页加载音乐列表。 */
  const load = useCallback(
    async (nextPage: number, pullRefresh = false) => {
      if (!generation || paging.current) return;
      // 1. 锁定分页并发状态，首屏非下拉刷新时先清空旧列表。
      paging.current = true;
      const attempt = ++requestNumber.current;
      setLoading(true);
      if (pullRefresh) setRefreshing(true);
      setError(undefined);
      if (nextPage === 1 && !pullRefresh) {
        setPage(0);
        setTotalPages(0);
        setRows([]);
      }
      try {
        // 2. 请求音乐分页接口，仅在仍是最新请求时更新列表。
        const result = await readMusicList(generation, {
          page: nextPage,
          pageSize: 20,
          keyword: keyword || undefined,
          status: statusFilter,
        });
        if (attempt !== requestNumber.current) return;
        setRows((current) => (nextPage === 1 ? result.records : [...current, ...result.records]));
        if (nextPage === 1) {
          const loadedIds = new Set(result.records.map((row) => row.musicId));
          setSelectedIds((current) => current.length ? current.filter((id) => loadedIds.has(id)) : current);
        }
        setTotal(result.total);
        setPage(result.page);
        setTotalPages(Number(result.totalPages));
      } catch (failure) {
        // 3. 会话失效时触发恢复，其余错误展示在列表错误卡片中。
        if (attempt !== requestNumber.current) return;
        if (isSessionEnded(failure)) void restore();
        else setError({ message: sessionErrorText(failure, '音乐列表加载失败'), page: nextPage, pullRefresh });
      } finally {
        if (attempt === requestNumber.current) {
          paging.current = false;
          setLoading(false);
          setRefreshing(false);
        }
      }
    },
    [generation, keyword, restore, statusFilter],
  );

  /** 停止当前试听，同时使尚未返回的准备结果失效。 */
  const stopAudition = useCallback(() => {
    auditionRequest.current += 1;
    setAudioBusyKey(null);
    setPlayingKey(null);
    void stopNativeAudio();
  }, []);

  function auditionLabel(key: string, idle: string) {
    if (audioBusyKey === key) return '取消加载';
    if (playingKey === key) return '停止试听';
    return idle;
  }

  useFocusEffect(
    useCallback(() => {
      void load(1);
      return () => {
        requestNumber.current += 1;
        detailRequest.current += 1;
        paging.current = false;
        stopAudition();
      };
    }, [load, stopAudition]),
  );

  /** 清空当前列表与多选状态，并使进行中的旧请求失效。 */
  function clearResults() {
    requestNumber.current += 1;
    paging.current = false;
    setRows([]);
    setPage(0);
    setTotalPages(0);
    setError(undefined);
    setLoading(true);
    setSelectedIds([]);
  }

  /** 提交标题或歌手搜索词并触发列表重载。 */
  function submitSearch() {
    const text = search.trim();
    if (text === keyword) return;
    clearResults();
    setKeyword(text);
  }

  /** 清空搜索输入并在存在已生效关键词时重置列表。 */
  function clearSearch() {
    setSearch('');
    if (!keyword) return;
    clearResults();
    setKeyword('');
  }

  /** 打开筛选抽屉并同步当前生效的展示状态筛选。 */
  function openFilterDrawer() {
    setDraftStatus(statusFilter);
    setFilterOpen(true);
  }

  /** 应用筛选抽屉中的展示状态条件并重新查询列表。 */
  function applyFilter() {
    setFilterOpen(false);
    if (draftStatus === statusFilter) return;
    clearResults();
    setStatusFilter(draftStatus);
  }

  /** 重置搜索关键词与展示状态筛选。 */
  function resetFilter() {
    setFilterOpen(false);
    setSearch('');
    if (!keyword && statusFilter === null) return;
    clearResults();
    setKeyword('');
    setStatusFilter(null);
  }

  /** 切换试听曲目，忽略旧播放器的准备结果与结束通知。 */
  async function toggleAudition(key: string, audioUrl: string) {
    if (!generation) return;
    if (playingKey === key || audioBusyKey === key) {
      stopAudition();
      return;
    }
    const attempt = ++auditionRequest.current;
    setPlayingKey(null);
    setAudioBusyKey(key);
    const onEnded = (error?: string | null) => {
      if (attempt !== auditionRequest.current) return;
      setPlayingKey(null);
      const text = audioErrorText(error);
      if (text) setNotice({ text, tone: 'error' });
    };
    try {
      const localFileId = extractMusicFileId(audioUrl);
      const res = localFileId
        ? await playAdminFileAudio(localFileId, generation, onEnded)
        : await playNativeAudio(audioUrl.trim(), generation, onEnded);
      if (attempt !== auditionRequest.current) return;
      if (res.playing) {
        setPlayingKey(key);
      } else if (res.error) {
        onEnded(res.error);
      }
    } catch (failure) {
      if (attempt !== auditionRequest.current) return;
      if (isSessionEnded(failure)) void restore();
      else setNotice({ text: sessionErrorText(failure, '试听失败，请检查网络后重试'), tone: 'error' });
    } finally {
      if (attempt === auditionRequest.current) {
        setAudioBusyKey(null);
      }
    }
  }

  /** 打开曲目详情抽屉并拉取最新详情与并发版本号。 */
  const openDetail = useCallback(
    async (id: string) => {
      if (!generation) return;
      // 1. 递增详情请求序号并重置旧详情状态。
      const attempt = ++detailRequest.current;
      setDetailId(id);
      setDetailData(null);
      setDetailError('');
      setDetailLoading(true);
      try {
        // 2. 拉取曲目详情，忽略已过期的并发响应。
        const result = await readMusicDetail(generation, id);
        if (attempt !== detailRequest.current) return;
        setDetailData(result);
      } catch (failure) {
        if (attempt !== detailRequest.current) return;
        if (isSessionEnded(failure)) {
          setDetailId(null);
          void restore();
        } else {
          setDetailError(sessionErrorText(failure, '音乐详情加载失败'));
        }
      } finally {
        if (attempt === detailRequest.current) {
          setDetailLoading(false);
        }
      }
    },
    [generation, restore],
  );

  function editField(field: MusicOverride, patch: Partial<typeof draft>) {
    setDraft((current) => editMusicField(current, field, patch));
  }

  /** 换音频时清掉旧的自动值，打开详情时先保留已保存的内容。 */
  function changeAudio(url: string, opening = false, embedded?: AudioMetadata | null, filename = '') {
    metadataRequest.current += 1;
    setAudioInput(url);
    setFilenameTitle(filename.replace(/\.[^.]+$/, ''));
    setMetadata(embedded ?? null);
    setMetadataRevision(undefined);
    setMetadataError('');
    setMetadataBusy(false);
    if (!opening) {
      setDraft((current) => applyAudioDefaults(current, embedded ?? null));
    }
    const id = extractMusicFileId(url);
    if (id && canQueryFiles) {
      void loadMetadata(id);
    }
  }

  /** 只接收当前音频的结果，等待期间手填的值也要保留。 */
  async function loadMetadata(id: string, revision?: string) {
    if (!generation || !canQueryFiles || (revision && !canUpload)) return;
    const request = ++metadataRequest.current;
    setMetadataBusy(true);
    setMetadataError('');
    try {
      const result = revision
        ? await reparseAudioMetadata(generation, id, revision)
        : await readAudioMetadata(generation, id);
      if (request !== metadataRequest.current) return;
      setMetadata(result.data);
      setMetadataRevision(result.revision);
      setDraft((current) => applyAudioDefaults(current, result.data));
    } catch (error) {
      if (request !== metadataRequest.current) return;
      if (isSessionEnded(error)) {
        void restore();
        return;
      }
      setMetadataRevision(undefined);
      setMetadataError(error instanceof SessionError && error.status === 412
        ? '标签已更新，请重新读取'
        : sessionErrorText(error, '读取音频标签失败'));
    } finally {
      if (request === metadataRequest.current) setMetadataBusy(false);
    }
  }

  function resetButton(field: MusicOverride | 'ALL', label: string) {
    if (!metadata || !draft.overrideFields.length) return null;
    if (field !== 'ALL' && !draft.overrideFields.includes(field)) return null;
    return (
      <PressableScale
        accessibilityRole="button"
        accessibilityLabel={label + '恢复默认'}
        disabled={saving || !!uploadingField || metadataBusy}
        onPress={() => setDraft((current) => applyAudioDefaults(current, metadata, field))}>
        <ThemedText type="caption" themeColor="textSecondary">
          {field === 'ALL' ? '全部恢复默认' : '恢复默认'}
        </ThemedText>
      </PressableScale>
    );
  }

  /** 打开新建曲目表单并初始化默认字段。 */
  function openCreate() {
    setEditorMode('create');
    setOriginal(null);
    setEditRevision(null);
    setDraft(musicDraft());
    changeAudio('');
    setSortInput('0');
    setStatusInput(1);
    setFormError('');
    setFormConflict(false);
  }

  /** 根据曲目详情与版本号打开编辑表单。 */
  function openEdit(music: MusicItem, revision: string) {
    stopAudition();
    setDetailId(null);
    setEditorMode('edit');
    setOriginal(music);
    setEditRevision(revision);
    setDraft(musicDraft(music));
    changeAudio(music.audioUrl, true);
    setSortInput(String(music.sortOrder));
    setStatusInput(music.status);
    setFormError('');
    setFormConflict(false);
  }

  /** 上传公开封面并回填地址。 */
  async function uploadCover() {
    if (!generation || !canUpload || uploadingField || saving) return;
    setUploadingField('cover');
    setFormError('');
    try {
      const picked = await pickAdminFile(generation, 'image');
      if (!picked) return;
      const publicUrl = await trackUpload(picked.name, (onProgress) =>
        uploadDisplayImage(generation, picked.uri, 'MUSIC_COVER', onProgress),
      );
      editField('COVER', { cover: publicUrl });
      setNotice({ text: '封面已上传并回填表单，保存曲目后生效', tone: 'success' });
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setFormError(sessionErrorText(failure, '文件上传失败'));
    } finally {
      setUploadingField(null);
    }
  }

  /** 选择并上传曲目的音频或歌词文件。 */
  async function uploadField(field: 'audio' | 'lyric') {
    if (!generation || !canUpload) return;
    const picked = await pickAdminFile(generation, field);
    if (!picked) return;
    setUploadingField(field);
    setFormError('');
    try {
      if (field === 'audio') {
        const uploaded = await trackUpload(picked.name, (onProgress) =>
          uploadAttachmentFile(generation, picked.uri, 'SONG', onProgress),
        );
        changeAudio(musicFilePath(uploaded.fileId), false, uploaded.audioMetadata, uploaded.originalName);
        setNotice({ text: '音频已上传并回填表单，保存曲目后才会建立引用', tone: 'success' });
      } else {
        const uploaded = await trackUpload(picked.name, (onProgress) =>
          uploadAttachmentFile(generation, picked.uri, 'LYRIC', onProgress),
        );
        editField('LYRIC', {
          lyric: musicFilePath(uploaded.fileId),
          lyricType: inferLyricType(uploaded.originalName),
        });
        setNotice({ text: '歌词已上传并回填表单，保存曲目后才会建立引用', tone: 'success' });
      }
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setFormError(sessionErrorText(failure, '文件上传失败'));
    } finally {
      setUploadingField(null);
    }
  }

  /** 发生 412 版本冲突后重新读取最新曲目版本号，保留当前表单输入。 */
  async function reloadEditRevision() {
    if (!generation || !editId) return;
    setSaving(true);
    try {
      const latest = await readMusicDetail(generation, editId);
      setEditRevision(latest.revision);
      setOriginal(latest.music);
      setFormConflict(false);
      setFormError('');
      setNotice({ text: `已读取最新曲目（${latest.music.title}），请核对后重新保存`, tone: 'warning' });
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setFormError(sessionErrorText(failure, '重读曲目失败'));
    } finally {
      setSaving(false);
    }
  }

  /** 校验并提交曲目的新建或编辑表单。 */
  async function submitForm() {
    if (!generation || !editorMode) return;
    // 1. 整理并校验曲目标题、音频地址、时长与排序权重。
    if (metadataBusy) return;
    const form = !draft.title && titleFallback
      ? editMusicField(draft, 'TITLE', { title: titleFallback })
      : draft;
    const payload = musicPayload(form, audioInput, Number(sortInput.trim() || '0'));
    const { title, durationSeconds, audioUrl, sortOrder } = payload;

    if (!title || title.length > 200) {
      setFormError('请输入 1～200 字的曲目标题');
      return;
    }
    if (!audioUrl) {
      setFormError('请上传音频文件或填写音频地址');
      return;
    }
    if (
      durationSeconds !== null &&
      (!Number.isInteger(durationSeconds) || durationSeconds < 0 || durationSeconds > 4294967295)
    ) {
      setFormError('时长须为 0～4294967295 的整数秒');
      return;
    }
    if (!Number.isInteger(sortOrder) || sortOrder < -2147483648 || sortOrder > 2147483647) {
      setFormError('排序权重须为 32 位整数');
      return;
    }

    // 2. 按模式调用创建或带版本号的更新接口，成功后刷新列表。
    setSaving(true);
    setFormError('');
    setFormConflict(false);
    try {
      if (editorMode === 'create') {
        await createMusic(generation, { ...payload, status: statusInput });
        stopAudition();
        setEditorMode(null);
        setNotice({ text: '已添加曲目并建立文件引用', tone: 'success' });
      } else if (editId && editRevision) {
        const updated = await updateMusic(generation, editId, editRevision, payload);
        setEditRevision(updated.revision);
        setOriginal(updated.music);
        if (statusInput !== original.status) {
          await batchUpdateMusicStatus(generation, [{ id: editId, revision: updated.revision }], statusInput);
        }
        stopAudition();
        setEditorMode(null);
        setNotice({ text: '曲目已保存', tone: 'success' });
      }
      await load(1, true);
    } catch (failure) {
      // 3. 区分会话失效、412 并发冲突与普通保存错误。
      if (isSessionEnded(failure)) {
        stopAudition();
        setEditorMode(null);
        void restore();
      } else if (failure instanceof SessionError && (failure.status === 412 || failure.code === 'REVISION_CONFLICT')) {
        setFormConflict(true);
        setFormError('该曲目已被其他人修改，请重读最新版本后再提交');
      } else {
        setFormError(sessionErrorText(failure, '保存曲目失败'));
      }
    } finally {
      setSaving(false);
    }
  }

  /** 批量更新指定曲目的展示状态，提交前先补齐每首曲目的最新版本号。 */
  async function executeBatchStatus(ids: string[], targetStatus: MusicStatus) {
    if (!generation || ids.length === 0) return;
    const op = requestNumber.current;
    setBatchBusy(true);
    try {
      // 1. 拉取待操作曲目的最新版本号并提交批量状态更新。
      const items = await prepareMusicBatchItems(generation, ids, () => op !== requestNumber.current);
      await batchUpdateMusicStatus(generation, items, targetStatus);
      // 2. 清理多选态，按需刷新当前详情并重载列表。
      setNotice({ text: targetStatus === 1 ? `已展示 ${ids.length} 首曲目` : `已隐藏 ${ids.length} 首曲目`, tone: 'success' });
      setSelectedIds([]);
      setSelecting(false);
      const activeKey = audioBusyKey ?? playingKey;
      if (ids.some((id) => activeKey === id || activeKey === `detail:${id}`)) {
        stopAudition();
      }
      if (detailId && ids.includes(detailId)) {
        await openDetail(detailId);
      }
      await load(1, true);
    } catch (failure) {
      if (failure instanceof SessionError && failure.code === 'ABORTED') return;
      if (isSessionEnded(failure)) void restore();
      else setNotice({ text: sessionErrorText(failure, '更新曲目状态失败'), tone: 'error' });
    } finally {
      setBatchBusy(false);
    }
  }

  /** 执行确认后的曲目批量删除，并同步清理详情抽屉与多选状态。 */
  async function executeDelete() {
    if (!generation || !confirmDeleteIds || confirmDeleteIds.length === 0) return;
    const ids = confirmDeleteIds;
    setConfirmDeleteIds(null);
    const op = requestNumber.current;
    setBatchBusy(true);
    try {
      // 1. 获取待删除曲目的最新版本号并执行批量删除。
      const items = await prepareMusicBatchItems(generation, ids, () => op !== requestNumber.current);
      await batchDeleteMusic(generation, items);
      // 2. 提示结果、清理多选与已删除详情，再刷新列表。
      setNotice({ text: `已删除 ${ids.length} 首曲目`, tone: 'warning' });
      setSelectedIds([]);
      setSelecting(false);
      const activeKey = audioBusyKey ?? playingKey;
      if (ids.some((id) => activeKey === id || activeKey === `detail:${id}`)) {
        stopAudition();
      }
      if (detailId && ids.includes(detailId)) {
        setDetailId(null);
        setDetailData(null);
      }
      await load(1, true);
    } catch (failure) {
      if (failure instanceof SessionError && failure.code === 'ABORTED') return;
      if (isSessionEnded(failure)) void restore();
      else setNotice({ text: sessionErrorText(failure, '删除曲目失败'), tone: 'error' });
    } finally {
      setBatchBusy(false);
    }
  }

  const allVisibleSelected = rows.length > 0 && rows.every((row) => selectedIds.includes(row.musicId));

  const selectionActions: SelectionAction[] = [
    ...(canUpdate
      ? [
          {
            key: 'show',
            label: '展示',
            variant: 'success' as const,
            onPress: () => void executeBatchStatus([...selectedIds], 1),
          },
          {
            key: 'hide',
            label: '隐藏',
            variant: 'warning' as const,
            onPress: () => void executeBatchStatus([...selectedIds], 0),
          },
        ]
      : []),
    ...(canDelete
      ? [
          {
            key: 'delete',
            label: '删除',
            variant: 'danger' as const,
            onPress: () => setConfirmDeleteIds([...selectedIds]),
          },
        ]
      : []),
  ];

  const activeFilterCount = statusFilter !== null ? 1 : 0;

  if (!account) return null;

  /** 退出多选并清空已选项。 */
  function exitSelection() {
    setSelecting(false);
    setSelectedIds([]);
  }

  return (
    <>
    <AdminScreen
      title="音乐管理"
      leading={<HeaderBackButton onPress={() => (router.canGoBack() ? router.back() : router.replace(DASHBOARD_HREF))} />}
      primary={canCreate && { label: '新建', onPress: openCreate }}
      secondary={[
        canUpdate && { icon: 'sort', label: '手动排序', onPress: () => setOrderOpen(true) },
        canAnyBatch && {
          icon: 'select',
          label: '多选',
          onPress: () => {
            setSelectedIds([]);
            setSelecting(true);
          },
        },
      ]}
      onFinishSelection={activeSelecting && exitSelection}
      refreshing={refreshing}
      onRefresh={() => void load(1, true)}>
      <View style={styles.searchRow}>
        <View
          style={[
            styles.searchBar,
            { backgroundColor: colors.surface, borderColor: searchFocused ? colors.info : colors.inputBorder },
            cardShadow(isDark),
          ]}>
          <Pressable accessibilityRole="button" accessibilityLabel="搜索" onPress={submitSearch} style={styles.searchIcon}>
            <SymbolView
              name={{ ios: 'magnifyingglass', android: 'search' }}
              size={17}
              tintColor={searchFocused ? colors.text : colors.textMuted}
              accessible={false}
            />
          </Pressable>
          <TextInput
            accessibilityLabel="搜索曲目"
            placeholder="搜索标题或歌手"
            placeholderTextColor={colors.textMuted}
            maxLength={100}
            returnKeyType="search"
            value={search}
            onFocus={() => setSearchFocused(true)}
            onBlur={() => setSearchFocused(false)}
            onChangeText={setSearch}
            onSubmitEditing={submitSearch}
            style={[styles.searchInput, { color: colors.text }]}
          />
          {search.length > 0 && (
            <Pressable accessibilityRole="button" accessibilityLabel="清除搜索" onPress={clearSearch} style={styles.clearIcon}>
              <SymbolView name={{ ios: 'xmark.circle.fill', android: 'close' }} size={16} tintColor={colors.textMuted} accessible={false} />
            </Pressable>
          )}
        </View>

        <ToolbarButton icon="filter" label="筛选条件" count={activeFilterCount} onPress={openFilterDrawer} />
      </View>

      {activeSelecting && (
        <SelectionBar
          selectedCount={selectedIds.length}
          allVisibleSelected={allVisibleSelected}
          busy={batchBusy}
          onToggleSelectAll={() => setSelectedIds(allVisibleSelected ? [] : rows.map((row) => row.musicId))}
          onClear={() => setSelectedIds([])}
          actions={selectionActions}
        />
      )}

      {!loading && rows.length > 0 && (
        <ThemedText type="caption" themeColor="textMuted">
          共 {total} 首曲目
        </ThemedText>
      )}

      {loading && rows.length === 0 && <ResourceListSkeleton label="正在加载音乐" />}

      <View style={styles.listStack}>
        {rows.map((row) => {
          const checked = selectedIds.includes(row.musicId);
          const isPlaying = playingKey === row.musicId;
          const isBusy = audioBusyKey === row.musicId;
          return (
            <PressableScale
              key={row.musicId}
              accessibilityRole="button"
              accessibilityLabel={row.title}
              accessibilityState={selecting ? { selected: checked } : undefined}
              onPress={() =>
                selecting
                  ? setSelectedIds((cur) => (cur.includes(row.musicId) ? cur.filter((x) => x !== row.musicId) : [...cur, row.musicId]))
                  : void openDetail(row.musicId)
              }
              onLongPress={() => {
                if (!canAnyBatch) return;
                setSelecting(true);
                setSelectedIds((cur) => (cur.includes(row.musicId) ? cur : [...cur, row.musicId]));
              }}
              style={[
                styles.card,
                selectionCardStyle(colors, checked),
                cardShadow(isDark),
              ]}>
              <View style={styles.rowBetween}>
                <View style={styles.tagRow}>
                  {selecting && <SelectionCheckbox selected={checked} />}
                  <AdminBadge label={row.status === 1 ? '展示中' : '已隐藏'} tone={row.status === 1 ? 'success' : 'violet'} dot />
                  {row.lyricType && <AdminBadge label={row.lyricType.toUpperCase()} tone={lyricTones[row.lyricType]} />}
                </View>
                <PressableScale
                  accessibilityRole="button"
                  accessibilityLabel={isPlaying || isBusy ? '停止试听' : '试听'}
                  onPress={() => void toggleAudition(row.musicId, row.audioUrl)}
                  style={[styles.playPill, { backgroundColor: colors.backgroundElement }]}>
                  <ThemedText type="caption" style={styles.playPillText}>
                    {auditionLabel(row.musicId, '试听')}
                  </ThemedText>
                </PressableScale>
              </View>
              <ThemedText style={styles.itemTitle}>{row.title}</ThemedText>
              <ThemedText type="caption" themeColor="textMuted">
                {row.artist || '未知歌手'}{row.album ? ` · ${row.album}` : ''} · 排序 {row.sortOrder}
                {row.durationSeconds != null ? ` · ${row.durationSeconds}s` : ''}
              </ThemedText>
            </PressableScale>
          );
        })}
      </View>

      {!loading && error ? <ResourceErrorCard message={error.message} onRetry={() => void load(error.page, error.pullRefresh)} /> : null}
      {!loading && !error && rows.length === 0 && (
        <ResourceEmptyCard icon={{ ios: 'music.note', android: 'music_note' }} title="暂无背景音乐" />
      )}
      {!loading && !error && page < totalPages && (
        <ActionButton label="加载更多" variant="secondary" onPress={() => void load(page + 1)} />
      )}

      {filterOpen && (
        <FilterDrawer title="筛选音乐" close={() => setFilterOpen(false)} onReset={resetFilter} onApply={applyFilter}>
          <FilterOptionGroup
            label="展示状态"
            value={draftStatus}
            onChange={setDraftStatus}
            options={[
              { label: '全部', value: null },
              { label: '展示中', value: 1 },
              { label: '已隐藏', value: 0 },
            ]}
          />
        </FilterDrawer>
      )}

      {detailId && (
        <BottomSheet
          title="曲目详情"
          close={() => {
            if (playingKey === `detail:${detailId}` || audioBusyKey === `detail:${detailId}`) {
              stopAudition();
            }
            setDetailId(null);
            setDetailData(null);
            setDetailError('');
          }}>
          {detailLoading ? (
            <View style={styles.loadingBox}>
              <ActivityIndicator color={colors.text} />
            </View>
          ) : detailError ? (
            <ResourceErrorCard message={detailError} onRetry={() => void openDetail(detailId)} />
          ) : detailData ? (
            <View style={styles.detailStack}>
              <DetailCard>
                <DetailRow label="曲目名称" value={detailData.music.title} />
                {!!detailData.music.album && <DetailRow label="专辑" value={detailData.music.album} />}
                <DetailRow label="歌手" value={detailData.music.artist || '未知'} />
                <DetailRow label="展示状态">
                  <AdminBadge
                    label={detailData.music.status === 1 ? '展示中' : '已隐藏'}
                    tone={detailData.music.status === 1 ? 'success' : 'violet'}
                    dot
                  />
                </DetailRow>
                <DetailRow label="曲目 ID" value={detailData.music.musicId} mono />
                <DetailRow label="排序权重" value={detailData.music.sortOrder} mono />
                <DetailRow label="时长" value={detailData.music.durationSeconds != null ? `${detailData.music.durationSeconds} 秒` : '未设置'} />
                <DetailRow label="音频地址" value={detailData.music.audioUrl} mono />
                <DetailRow label="歌词地址" value={detailData.music.lyricUrl || '无'} mono />
                {detailData.music.lyricType && (
                  <DetailRow label="歌词格式">
                    <AdminBadge label={detailData.music.lyricType.toUpperCase()} tone={lyricTones[detailData.music.lyricType]} />
                  </DetailRow>
                )}
              </DetailCard>
              <ActionButton
                label={auditionLabel(`detail:${detailId}`, '试听音频')}
                variant={playingKey === `detail:${detailData.music.musicId}` ? 'danger' : 'secondary'}
                onPress={() => void toggleAudition(`detail:${detailData.music.musicId}`, detailData.music.audioUrl)}
              />
              <ActionRow style={styles.sheetActionsWrap}>
                {canUpdate && (
                  <ActionButton
                    label="编辑"
                    onPress={() => openEdit(detailData.music, detailData.revision)}
                    style={styles.sheetBtn}
                  />
                )}
                {canUpdate && (
                  <ActionButton
                    label={detailData.music.status === 1 ? '设为隐藏' : '设为展示'}
                    variant={detailData.music.status === 1 ? 'warning' : 'success'}
                    disabled={batchBusy}
                    onPress={() =>
                      void executeBatchStatus([detailData.music.musicId], detailData.music.status === 1 ? 0 : 1)
                    }
                    style={styles.sheetBtn}
                  />
                )}
                {canDelete && (
                  <ActionButton
                    label="删除"
                    variant="danger"
                    disabled={batchBusy}
                    onPress={() => setConfirmDeleteIds([detailData.music.musicId])}
                    style={styles.sheetBtn}
                  />
                )}
              </ActionRow>
            </View>
          ) : null}
        </BottomSheet>
      )}

      {editorMode && (
        <BottomSheet
          title={editorMode === 'create' ? '新建曲目' : '编辑曲目'}
          dismissDisabled={saving || !!uploadingField}
          close={() => {
            stopAudition();
            setEditorMode(null);
          }}>
          <View style={styles.formStack}>
            <View style={styles.fieldGroup}>
              <ThemedText type="smallBold" themeColor="textSecondary">
                曲目标题
              </ThemedText>
              <TextInput
                accessibilityLabel="曲目标题"
                placeholder="例如：晴天"
                placeholderTextColor={colors.textMuted}
                maxLength={200}
                value={draft.title || titleFallback}
                onChangeText={(text) => editField('TITLE', { title: text })}
                style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
              />
              {resetButton('TITLE', '标题')}
            </View>
            <View style={styles.fieldGroup}>
              <ThemedText type="smallBold" themeColor="textSecondary">
                歌手（可选）
              </ThemedText>
              <TextInput
                accessibilityLabel="歌手"
                placeholder="例如：歌手名"
                placeholderTextColor={colors.textMuted}
                maxLength={200}
                value={draft.artist}
                onChangeText={(text) => editField('ARTIST', { artist: text })}
                style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
              />
              {resetButton('ARTIST', '歌手')}
            </View>
            <View style={styles.fieldGroup}>
              <ThemedText type="smallBold" themeColor="textSecondary">
                专辑（可选）
              </ThemedText>
              <TextInput
                accessibilityLabel="专辑"
                placeholder="例如：专辑名"
                placeholderTextColor={colors.textMuted}
                maxLength={200}
                value={draft.album}
                onChangeText={(text) => editField('ALBUM', { album: text })}
                style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
              />
              {resetButton('ALBUM', '专辑')}
            </View>
            <View style={styles.fieldGroup}>
              <View style={styles.rowBetween}>
                <ThemedText type="smallBold" themeColor="textSecondary">
                  音频地址
                </ThemedText>
                <View style={styles.inlineLinks}>
                  {canUpload && (
                    <PressableScale
                      accessibilityRole="button"
                      accessibilityLabel="上传音频"
                      disabled={!!uploadingField}
                      onPress={() => void uploadField('audio')}>
                      <ThemedText type="caption" themeColor="text">
                        {uploadingField === 'audio' ? '上传中…' : '上传音频'}
                      </ThemedText>
                    </PressableScale>
                  )}
                  {!!audioInput.trim() && (
                    <PressableScale
                      accessibilityRole="button"
                      accessibilityLabel="试听表单音频"
                      onPress={() => void toggleAudition('form', audioInput)}>
                      <ThemedText type="caption" themeColor="textSecondary">
                        {auditionLabel('form', '试听')}
                      </ThemedText>
                    </PressableScale>
                  )}
                </View>
              </View>
              <TextInput
                accessibilityLabel="音频地址"
                placeholder="/api/v1/blog/music/files/... 或 https://..."
                placeholderTextColor={colors.textMuted}
                autoCapitalize="none"
                maxLength={2048}
                value={audioInput}
                onChangeText={(url) => changeAudio(url)}
                style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
              />
              {audioFileId && canQueryFiles && (
                <View style={styles.fieldGroup}>
                  <ThemedText type="caption" themeColor="textSecondary">
                    {metadataBusy ? '正在读取音频标签…' : metadataError || metadataStatus}
                  </ThemedText>
                  <View style={styles.inlineLinks}>
                    {(!metadataRevision || canUpload) && !metadataBusy && (
                      <PressableScale
                        accessibilityRole="button"
                        disabled={saving || !!uploadingField}
                        onPress={() => void loadMetadata(audioFileId, metadataRevision)}>
                        <ThemedText type="caption">{metadataRevision ? '重新解析' : '重新读取'}</ThemedText>
                      </PressableScale>
                    )}
                    {resetButton('ALL', '全部')}
                  </View>
                </View>
              )}
              {canUpload && <ThemedText type="caption" themeColor="textSecondary">{audioUploadHint}</ThemedText>}
              {uploadingField === 'audio' && <FileUploadProgress progress={progress} />}
            </View>
            <View style={styles.fieldGroup}>
              <View style={styles.rowBetween}>
                <ThemedText type="smallBold" themeColor="textSecondary">
                  歌词地址（可选）
                </ThemedText>
                {canUpload && (
                  <PressableScale
                    accessibilityRole="button"
                    accessibilityLabel="上传歌词"
                    disabled={!!uploadingField}
                    onPress={() => void uploadField('lyric')}>
                    <ThemedText type="caption" themeColor="text">
                      {uploadingField === 'lyric' ? '上传中…' : '上传歌词'}
                    </ThemedText>
                  </PressableScale>
                )}
              </View>
              <TextInput
                accessibilityLabel="歌词地址"
                placeholder="可上传或留空"
                placeholderTextColor={colors.textMuted}
                autoCapitalize="none"
                maxLength={2048}
                value={draft.lyric}
                onChangeText={(text) => {
                  editField('LYRIC', { lyric: text, lyricType: text.trim() ? draft.lyricType ?? 'lrc' : null });
                }}
                style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
              />
              {resetButton('LYRIC', '歌词')}
              {uploadingField === 'lyric' && <FileUploadProgress progress={progress} />}
            </View>
            {!!draft.lyric.trim() && (
              <FilterOptionGroup
                label="歌词格式"
                value={draft.lyricType ?? 'lrc'}
                onChange={(lyricType: LyricType) => editField('LYRIC', { lyricType })}
                options={[
                  { label: 'LRC', value: 'lrc' },
                  { label: 'JSON', value: 'json' },
                  { label: 'TXT', value: 'txt' },
                ]}
              />
            )}
            <View style={styles.fieldGroup}>
              <ThemedText type="smallBold" themeColor="textSecondary">封面图地址（可选）</ThemedText>
              <ImageUploadField
                kind="music"
                {...cover}
                generation={generation}
                uploading={uploadingField === 'cover'}
                uploadDisabled={saving || !!uploadingField}
                progress={uploadingField === 'cover' ? progress : null}
                notice={formError}
                onUpload={canUpload ? () => void uploadCover() : undefined}
              />
              <TextInput
                accessibilityLabel="封面图地址"
                placeholder="https://... 或留空"
                placeholderTextColor={colors.textMuted}
                autoCapitalize="none"
                maxLength={2048}
                value={draft.cover}
                onChangeText={(text) => editField('COVER', { cover: text })}
                style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
              />
              {resetButton('COVER', '封面')}
              {uploadingField === 'cover' && <FileUploadProgress progress={progress} />}
            </View>
            <View style={styles.rowPair}>
              <View style={[styles.fieldGroup, styles.halfField]}>
                <ThemedText type="smallBold" themeColor="textSecondary">
                  时长（秒，可选）
                </ThemedText>
                <TextInput
                  accessibilityLabel="时长秒数"
                  placeholder="整数秒"
                  placeholderTextColor={colors.textMuted}
                  keyboardType="number-pad"
                  value={draft.duration}
                  onChangeText={(text) => editField('DURATION', { duration: text })}
                  style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
                />
                {resetButton('DURATION', '时长')}
              </View>
              <View style={[styles.fieldGroup, styles.halfField]}>
                <ThemedText type="smallBold" themeColor="textSecondary">
                  排序权重
                </ThemedText>
                <TextInput
                  accessibilityLabel="排序权重"
                  keyboardType="numbers-and-punctuation"
                  value={sortInput}
                  onChangeText={setSortInput}
                  style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
                />
              </View>
            </View>
            <FilterOptionGroup
              label={editorMode === 'create' ? '初始状态' : '展示状态'}
              value={statusInput}
              onChange={setStatusInput}
              options={[
                { label: '展示中', value: 1 },
                { label: '已隐藏', value: 0 },
              ]}
            />
            {!!formError && (
              <ThemedText accessibilityRole="alert" type="small" themeColor="danger">
                {formError}
              </ThemedText>
            )}
            <View style={styles.sheetActions}>
              {formConflict && (
                <ActionButton
                  label="重读最新版本"
                  variant="secondary"
                  loading={saving}
                  disabled={saving}
                  onPress={() => void reloadEditRevision()}
                  style={styles.sheetBtn}
                />
              )}
              <ActionButton
                label="保存曲目"
                loading={saving}
                disabled={saving || !!uploadingField || metadataBusy}
                onPress={() => void submitForm()}
                style={styles.sheetBtn}
              />
            </View>
          </View>
        </BottomSheet>
      )}

      {orderOpen && generation && (
        <ManualOrderSheet
          title="调整音乐顺序"
          generation={generation}
          loadOrder={readMusicSortOrder}
          saveOrder={saveMusicSortOrder}
          onSessionEnded={() => void restore()}
          onSaved={() => {
            setOrderOpen(false);
            setNotice({ text: '音乐排序已保存', tone: 'success' });
            void load(1, true);
          }}
          close={() => setOrderOpen(false)}
        />
      )}

      {confirmDeleteIds && (
        <BottomSheet hideCloseButton title="删除曲目" compact close={() => setConfirmDeleteIds(null)}>
          <View style={[styles.warnBox, { backgroundColor: colors.dangerSoft, borderColor: colors.dangerBorder }]}>
            <ThemedText type="small" themeColor="danger">
              确认删除选中的 {confirmDeleteIds.length} 首曲目？删除后将解除对音频、歌词与封面的文件引用且不可恢复。
            </ThemedText>
          </View>
          <View style={styles.sheetActions}>
            <ActionButton label="取消" variant="secondary" onPress={() => setConfirmDeleteIds(null)} style={styles.sheetBtn} />
            <ActionButton label="确认删除" variant="danger" onPress={() => void executeDelete()} style={styles.sheetBtn} />
          </View>
        </BottomSheet>
      )}

    </AdminScreen>
    <ToastPill message={notice?.text} tone={notice?.tone} />
    </>
  );
}

const parseLabels = {
  READY: '音频标签已解析',
  PARTIAL: '部分标签未能读取',
  EMPTY: '未找到音频标签',
  UNSUPPORTED: '暂不支持此音频格式',
  FAILED: '音频标签解析失败',
};

const lyricTones = { lrc: 'teal', json: 'indigo', txt: 'bronze' } as const;

const styles = StyleSheet.create({
  searchRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  searchBar: {
    flex: 1,
    minHeight: 48,
    borderRadius: 14,
    borderWidth: 1,
    flexDirection: 'row',
    alignItems: 'center',
    paddingHorizontal: 2,
  },
  searchIcon: {
    width: 44,
    height: 44,
    alignItems: 'center',
    justifyContent: 'center',
  },
  searchInput: {
    flex: 1,
    minHeight: 44,
    fontSize: 14.5,
    paddingVertical: 0,
  },
  clearIcon: {
    width: 44,
    height: 44,
    alignItems: 'center',
    justifyContent: 'center',
  },
  listStack: {
    gap: 10,
  },
  card: {
    borderRadius: Radii.card,
    padding: 15,
    gap: 8,
  },
  rowBetween: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 8,
  },
  tagRow: {
    flex: 1,
    flexDirection: 'row',
    flexWrap: 'wrap',
    alignItems: 'center',
    gap: 6,
  },
  playPill: {
    paddingHorizontal: 12,
    paddingVertical: 6,
    borderRadius: Radii.pill,
  },
  playPillText: {
    fontWeight: '600',
  },
  itemTitle: {
    fontSize: 15.5,
    fontWeight: '600',
  },
  loadingBox: {
    paddingVertical: 24,
    alignItems: 'center',
  },
  detailStack: {
    gap: 12,
  },
  formStack: {
    gap: 12,
  },
  fieldGroup: {
    gap: 6,
  },
  inlineLinks: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
  },
  rowPair: {
    flexDirection: 'row',
    gap: 10,
  },
  halfField: {
    flex: 1,
  },
  input: {
    minHeight: 44,
    borderRadius: Radii.control,
    borderWidth: 1,
    paddingHorizontal: 12,
    fontSize: 14.5,
  },
  warnBox: {
    borderRadius: Radii.control,
    borderWidth: 1,
    padding: 12,
  },
  sheetActions: {
    flexDirection: 'row',
    gap: 8,
    marginTop: 4,
  },
  sheetActionsWrap: {
    gap: 8,
    marginTop: 4,
  },
  sheetBtn: {
    flexGrow: 1,
    minHeight: 48,
  },
});
