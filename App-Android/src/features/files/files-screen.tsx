import { Image } from 'expo-image';
import { router, useFocusEffect } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Pressable, ScrollView, StyleSheet, TextInput, View } from 'react-native';

import {
  batchDeleteFiles,
  audioUploadHint,
  downloadAdminFile,
  formatFileSize,
  pickAdminFile,
  audioErrorText,
  playAdminFileAudio,
  readFileDetail,
  readFiles,
  stopNativeAudio,
  uploadAttachmentFile,
  uploadDisplayImage,
  type BatchFileResultItem,
  type DownloadedAdminFile,
  type FileItem,
} from '@/api/file';
import { HeaderBackButton } from '@/components/admin-navigation-bar';
import { AdminBadge, type BadgeTone } from '@/components/admin-badge';
import { AdminScreen } from '@/components/admin-screen';
import { BottomSheet } from '@/components/bottom-sheet';
import { DetailCard, DetailRow } from '@/components/detail-card';
import { FilterDrawer } from '@/components/filter-drawer';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ResourceEmptyCard, ResourceErrorCard, ResourceListSkeleton, type ResourcePageError } from '@/components/resource-state-view';
import { SelectionBar, SelectionCheckbox, selectionCardStyle, type SelectionAction } from '@/components/selection-bar';
import { ThemedText } from '@/components/themed-text';
import { InfoTooltip } from '@/components/info-tooltip';
import { ToolbarButton } from '@/components/toolbar-button';
import { ToastPill, type ToastTone } from '@/components/toast-pill';
import { DASHBOARD_HREF } from '@/constants/routes';
import { cardShadow, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { useUploadProgress } from '@/hooks/use-upload-progress';
import { FileUploadProgress } from '@/components/file-upload-progress';
import { isSessionEnded, sessionErrorText } from '@/lib/api-client';
import { canBrowseFiles, hasPermission, useSession } from '@/session/session';

const storageTones = new Map<string, BadgeTone>([['local', 'cyan'], ['oss', 'indigo']]);

const fileUsageLabels: Record<string, string> = {
  ARTICLE_COVER: '文章封面',
  ARTICLE_IMAGE: '文章配图',
  MUSIC_COVER: '音乐封面',
  AVATAR: '头像',
  LINK_AVATAR: '友链头像',
  EXPERIENCE_LOGO: '经历标志',
  ICON: '图标',
  IMAGE: '其他图片',
  SONG: '歌曲',
  LYRIC: '歌词',
  ATTACHMENT: '附件',
};

/** 将后端返回的上传用途枚举映射为中文名称。 */
function formatFileUsage(usages: readonly string[] | undefined, publicImage: boolean) {
  const usage = usages?.[0];
  if (!usage) return publicImage ? '公开展示图' : '普通附件';
  return fileUsageLabels[usage] ?? usage;
}

/** 文件管理页面，支持文件检索筛选、附件与公开展示图上传、流式预览及批量删除。 */
export default function FilesScreen() {
  const colors = useTheme();
  const isDark = colors.isDark;
  const { state, restore } = useSession();
  const account = state.phase === 'ready' && canBrowseFiles(state.account) ? state.account : undefined;
  const generation = account?.generation;

  const canUpload = !!account && hasPermission(account, 'blog:file:upload');
  const canDelete = !!account && hasPermission(account, 'blog:file:delete');

  const [search, setSearch] = useState('');
  const [searchFocused, setSearchFocused] = useState(false);
  const [keyword, setKeyword] = useState('');
  const [mimeFilter, setMimeFilter] = useState('');
  const [uploaderFilter, setUploaderFilter] = useState('');

  const [filterOpen, setFilterOpen] = useState(false);
  const [draftMime, setDraftMime] = useState('');
  const [draftUploader, setDraftUploader] = useState('');

  const [rows, setRows] = useState<FileItem[]>([]);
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
  const [deleteResults, setDeleteResults] = useState<BatchFileResultItem[] | null>(null);

  const [uploadSheetOpen, setUploadSheetOpen] = useState(false);
  const [uploadingKind, setUploadingKind] = useState<'attachment' | 'display' | null>(null);
  const uploading = uploadingKind !== null;
  const { progress, trackUpload } = useUploadProgress();
  const [lastDisplayUrl, setLastDisplayUrl] = useState<string | null>(null);

  const [detailId, setDetailId] = useState<string | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detailError, setDetailError] = useState('');
  const [detailData, setDetailData] = useState<FileItem | null>(null);
  const [previewLoading, setPreviewLoading] = useState(false);
  const [previewError, setPreviewError] = useState('');
  const [previewData, setPreviewData] = useState<DownloadedAdminFile | null>(null);
  const [audioPlaying, setAudioPlaying] = useState(false);
  let audioPreviewLabel = audioPlaying ? '停止试听' : '试听音频';
  if (previewLoading) audioPreviewLabel = '取消加载';

  const [notice, setNotice] = useState<{ text: string; tone: ToastTone }>();

  const requestNumber = useRef(0);
  const detailRequest = useRef(0);
  const paging = useRef(false);

  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(() => setNotice(undefined), 3800);
    return () => clearTimeout(timer);
  }, [notice]);

  const activeSelecting = canDelete && selecting;

  /** 按当前搜索词与筛选条件分页加载文件列表。 */
  const load = useCallback(
    async (nextPage: number, pullRefresh = false) => {
      if (!generation || paging.current) return;
      // 1. 锁定分页并发状态，首屏非下拉刷新时先清空旧数据。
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
        // 2. 拉取文件分页数据，仅在仍是最新请求时更新列表状态。
        const result = await readFiles(generation, {
          page: nextPage,
          pageSize: 20,
          keyword: keyword || undefined,
          mimeType: mimeFilter || undefined,
          uploaderId: uploaderFilter || undefined,
        });
        if (attempt !== requestNumber.current) return;
        setRows((current) => (nextPage === 1 ? result.records : [...current, ...result.records]));
        if (nextPage === 1) {
          const loadedIds = new Set(result.records.map((row) => row.fileId));
          setSelectedIds((current) => current.length ? current.filter((id) => loadedIds.has(id)) : current);
        }
        setTotal(result.total);
        setPage(result.page);
        setTotalPages(Number(result.totalPages));
      } catch (failure) {
        // 3. 会话失效时触发恢复，其余错误展示在列表错误卡片中。
        if (attempt !== requestNumber.current) return;
        if (isSessionEnded(failure)) void restore();
        else setError({ message: sessionErrorText(failure, '文件列表加载失败'), page: nextPage, pullRefresh });
      } finally {
        if (attempt === requestNumber.current) {
          paging.current = false;
          setLoading(false);
          setRefreshing(false);
        }
      }
    },
    [generation, keyword, mimeFilter, restore, uploaderFilter],
  );

  useFocusEffect(
    useCallback(() => {
      void load(1);
      return () => {
        requestNumber.current += 1;
        detailRequest.current += 1;
        paging.current = false;
        setAudioPlaying(false);
        setPreviewLoading(false);
        void stopNativeAudio();
      };
    }, [load]),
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

  /** 提交文件名搜索词并触发列表重载。 */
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

  /** 打开筛选抽屉并同步当前生效的 MIME 与上传者条件。 */
  function openFilterDrawer() {
    setDraftMime(mimeFilter);
    setDraftUploader(uploaderFilter);
    setFilterOpen(true);
  }

  /** 应用筛选抽屉中的草稿条件并重新查询列表。 */
  function applyFilter() {
    setFilterOpen(false);
    const mime = draftMime.trim();
    const uploader = draftUploader.trim();
    if (mime === mimeFilter && uploader === uploaderFilter) return;
    clearResults();
    setMimeFilter(mime);
    setUploaderFilter(uploader);
  }

  /** 重置搜索关键词与全部筛选条件。 */
  function resetFilter() {
    setFilterOpen(false);
    setSearch('');
    if (!keyword && !mimeFilter && !uploaderFilter) return;
    clearResults();
    setKeyword('');
    setMimeFilter('');
    setUploaderFilter('');
  }

  /** 打开文件详情抽屉，停止旧音频试听并拉取最新文件元数据。 */
  const openDetail = useCallback(
    async (id: string) => {
      if (!generation) return;
      // 1. 递增详情请求序号，停止已有试听并重置详情与预览状态。
      const attempt = ++detailRequest.current;
      void stopNativeAudio();
      setAudioPlaying(false);
      setDetailId(id);
      setDetailData(null);
      setDetailError('');
      setPreviewLoading(false);
      setPreviewData(null);
      setPreviewError('');
      setDetailLoading(true);
      try {
        // 2. 请求文件详情接口，忽略已过期的并发响应。
        const result = await readFileDetail(generation, id);
        if (attempt !== detailRequest.current) return;
        setDetailData(result);
      } catch (failure) {
        if (attempt !== detailRequest.current) return;
        if (isSessionEnded(failure)) {
          setDetailId(null);
          void restore();
        } else {
          setDetailError(sessionErrorText(failure, '文件详情加载失败'));
        }
      } finally {
        if (attempt === detailRequest.current) {
          setDetailLoading(false);
        }
      }
    },
    [generation, restore],
  );

  /** 通过后台受控下载接口流式读取原文件用于本地预览。 */
  async function loadStreamPreview(fileId: string) {
    if (!generation) return;
    const attempt = detailRequest.current;
    setPreviewLoading(true);
    setPreviewError('');
    try {
      const downloaded = await downloadAdminFile(generation, fileId);
      if (attempt !== detailRequest.current) return;
      setPreviewData(downloaded);
    } catch (failure) {
      if (attempt !== detailRequest.current) return;
      if (isSessionEnded(failure)) {
        setDetailId(null);
        void restore();
      } else {
        setPreviewError(sessionErrorText(failure, '下载失败，请检查网络和可用存储空间后重试'));
      }
    } finally {
      if (attempt === detailRequest.current) {
        setPreviewLoading(false);
      }
    }
  }

  /** 直接试听后台原文件，关闭详情或取消加载后忽略旧回调。 */
  async function toggleAudioPreview() {
    if (!generation || !detailData) return;
    const attempt = ++detailRequest.current;
    if (audioPlaying || previewLoading) {
      setAudioPlaying(false);
      setPreviewLoading(false);
      await stopNativeAudio();
      return;
    }
    setPreviewLoading(true);
    const onEnded = (error?: string | null) => {
      if (attempt !== detailRequest.current) return;
      setAudioPlaying(false);
      const text = audioErrorText(error);
      if (text) setNotice({ text, tone: 'error' });
    };
    try {
      const result = await playAdminFileAudio(detailData.fileId, generation, onEnded);
      if (attempt !== detailRequest.current) return;
      setAudioPlaying(result.playing);
      if (result.error) onEnded(result.error);
    } catch (failure) {
      if (attempt !== detailRequest.current) return;
      if (isSessionEnded(failure)) {
        setDetailId(null);
        void restore();
      } else {
        setNotice({ text: sessionErrorText(failure, '无法播放该音频文件'), tone: 'error' });
      }
    } finally {
      if (attempt === detailRequest.current) setPreviewLoading(false);
    }
  }

  /** 选择本地文件并上传为后台普通附件。 */
  async function handleUploadAttachment() {
    if (!generation || !canUpload || uploading) return;
    setUploadingKind('attachment');
    try {
      // 1. 调起系统文件选择器，用户取消时直接返回。
      const picked = await pickAdminFile(generation, 'any');
      if (!picked) return;
      // 2. 上传普通附件，成功后关闭抽屉并刷新文件列表。
      const uploaded = await trackUpload(picked.name, (onProgress) =>
        uploadAttachmentFile(generation, picked.uri, null, onProgress),
      );
      setUploadSheetOpen(false);
      setNotice({ text: `已上传普通附件：${uploaded.originalName}`, tone: 'success' });
      await load(1, true);
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setNotice({ text: sessionErrorText(failure, '上传普通附件失败'), tone: 'error' });
    } finally {
      setUploadingKind(null);
    }
  }

  /** 选择本地图片并上传为公开展示图，成功后回显公开地址。 */
  async function handleUploadDisplayImage() {
    if (!generation || !canUpload || uploading) return;
    setUploadingKind('display');
    try {
      // 1. 调起系统图片选择器，用户取消时直接返回。
      const picked = await pickAdminFile(generation, 'image');
      if (!picked) return;
      // 2. 上传公开展示图，记录最新公开地址并刷新文件列表。
      const publicUrl = await trackUpload(picked.name, (onProgress) =>
        uploadDisplayImage(generation, picked.uri, 'IMAGE', onProgress),
      );
      setLastDisplayUrl(publicUrl);
      setNotice({ text: '公开展示图已上传', tone: 'success' });
      await load(1, true);
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setNotice({ text: sessionErrorText(failure, '上传公开展示图失败'), tone: 'error' });
    } finally {
      setUploadingKind(null);
    }
  }

  /** 执行确认后的文件批量删除，并逐项汇总成功与受引用保护的跳过结果。 */
  async function executeBatchDelete() {
    if (!generation || !confirmDeleteIds || confirmDeleteIds.length === 0) return;
    const ids = confirmDeleteIds;
    setConfirmDeleteIds(null);
    setBatchBusy(true);
    try {
      // 1. 调用批量删除接口并统计成功与受保护跳过的数量。
      const results = await batchDeleteFiles(generation, ids);
      setDeleteResults(results);
      const okCount = results.filter((item) => item.httpStatus === 200 && item.code === 'OK').length;
      const failCount = results.length - okCount;
      // 2. 展示汇总提示，清理多选态与已删除文件的详情抽屉并刷新列表。
      setNotice({
        text: failCount === 0 ? `已删除 ${okCount} 个文件` : `已删除 ${okCount} 个，${failCount} 个受保护未删除`,
        tone: failCount === 0 ? 'success' : 'warning',
      });
      setSelectedIds([]);
      setSelecting(false);
      if (detailId && results.some((item) => item.id === detailId && item.httpStatus === 200)) {
        detailRequest.current += 1;
        void stopNativeAudio();
        setDetailId(null);
        setDetailData(null);
      }
      await load(1, true);
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setNotice({ text: sessionErrorText(failure, '删除文件失败'), tone: 'error' });
    } finally {
      setBatchBusy(false);
    }
  }

  const allVisibleSelected = rows.length > 0 && rows.every((row) => selectedIds.includes(row.fileId));

  const selectionActions: SelectionAction[] = canDelete
    ? [
        {
          key: 'delete',
          label: '批量删除',
          variant: 'danger',
          onPress: () => setConfirmDeleteIds([...selectedIds]),
        },
      ]
    : [];

  const activeFilterCount = (mimeFilter ? 1 : 0) + (uploaderFilter ? 1 : 0);

  if (!account) return null;

  /** 退出多选并清空已选项。 */
  function exitSelection() {
    setSelecting(false);
    setSelectedIds([]);
  }

  return (
    <>
    <AdminScreen
      title="文件管理"
      leading={<HeaderBackButton onPress={() => (router.canGoBack() ? router.back() : router.replace(DASHBOARD_HREF))} />}
      primary={canUpload && { label: '上传', onPress: () => setUploadSheetOpen(true) }}
      secondary={[
        canDelete && {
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
            accessibilityLabel="搜索文件"
            placeholder="搜索文件名"
            placeholderTextColor={colors.textMuted}
            maxLength={255}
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
          onToggleSelectAll={() => setSelectedIds(allVisibleSelected ? [] : rows.map((row) => row.fileId))}
          onClear={() => setSelectedIds([])}
          actions={selectionActions}
        />
      )}

      {!loading && rows.length > 0 && (
        <ThemedText type="caption" themeColor="textMuted">
          共 {total} 个文件
        </ThemedText>
      )}

      {loading && rows.length === 0 && <ResourceListSkeleton label="正在加载文件" />}

      <View style={styles.listStack}>
        {rows.map((row) => {
          const checked = selectedIds.includes(row.fileId);
          const usageText = formatFileUsage(row.usages, row.publicImage);
          return (
            <PressableScale
              key={row.fileId}
              accessibilityRole="button"
              accessibilityLabel={row.originalName}
              accessibilityState={selecting ? { selected: checked } : undefined}
              onPress={() =>
                selecting
                  ? setSelectedIds((cur) => (cur.includes(row.fileId) ? cur.filter((x) => x !== row.fileId) : [...cur, row.fileId]))
                  : void openDetail(row.fileId)
              }
              onLongPress={() => {
                if (!canDelete) return;
                setSelecting(true);
                setSelectedIds((cur) => (cur.includes(row.fileId) ? cur : [...cur, row.fileId]));
              }}
              style={[
                styles.card,
                selectionCardStyle(colors, checked),
                cardShadow(isDark),
              ]}>
              <View style={styles.rowBetween}>
                <View style={styles.tagRow}>
                  {selecting && <SelectionCheckbox selected={checked} />}
                  <AdminBadge label={row.publicImage ? '公开展示图' : '普通附件'} tone={row.publicImage ? 'teal' : 'blue'} />
                  <ThemedText type="caption" themeColor="textSecondary">{usageText}</ThemedText>
                  <AdminBadge label={row.storageType} tone={storageTones.get(row.storageType)} />
                </View>
                <SymbolView name={{ ios: 'chevron.right', android: 'chevron_right' }} size={16} tintColor={colors.textMuted} accessible={false} />
              </View>
              <ThemedText style={styles.itemTitle} numberOfLines={1}>
                {row.originalName}
              </ThemedText>
              <ThemedText type="caption" themeColor="textMuted">
                {row.mimeType} · {formatFileSize(row.sizeBytes)} · ID {row.fileId}
              </ThemedText>
            </PressableScale>
          );
        })}
      </View>

      {!loading && error ? <ResourceErrorCard message={error.message} onRetry={() => void load(error.page, error.pullRefresh)} /> : null}
      {!loading && !error && rows.length === 0 && (
        <ResourceEmptyCard icon={{ ios: 'photo', android: 'image' }} title="暂无文件" />
      )}
      {!loading && !error && page < totalPages && (
        <ActionButton label="加载更多" variant="secondary" onPress={() => void load(page + 1)} />
      )}

      {filterOpen && (
        <FilterDrawer title="筛选文件" close={() => setFilterOpen(false)} onReset={resetFilter} onApply={applyFilter}>
          <View style={styles.fieldGroup}>
            <ThemedText type="smallBold" themeColor="textSecondary">
              MIME 类型（可选，如 image/webp、audio/mpeg）
            </ThemedText>
            <TextInput
              accessibilityLabel="MIME 类型"
              placeholder="例如：audio/mpeg"
              placeholderTextColor={colors.textMuted}
              autoCapitalize="none"
              value={draftMime}
              onChangeText={setDraftMime}
              style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
            />
          </View>
          <View style={styles.fieldGroup}>
            <ThemedText type="smallBold" themeColor="textSecondary">
              上传者 ID（可选）
            </ThemedText>
            <TextInput
              accessibilityLabel="上传者 ID"
              placeholder="输入十进制用户 ID"
              placeholderTextColor={colors.textMuted}
              keyboardType="number-pad"
              value={draftUploader}
              onChangeText={setDraftUploader}
              style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
            />
          </View>
        </FilterDrawer>
      )}

      {uploadSheetOpen && (
        <BottomSheet
          title="上传文件"
          compact
          dismissDisabled={uploading}
          close={() => setUploadSheetOpen(false)}
          headerAction={
            <InfoTooltip
              title="文件类型与大小限制"
              message={`${audioUploadHint}。图片最大 10 MB，歌词最大 1 MB。公开展示图支持 PNG、JPEG 和 WebP。`}
            />
          }>
          <View style={styles.detailStack}>
            <FileUploadProgress progress={progress} />
            <ActionButton
              label="普通附件"
              accessibilityLabel="上传普通附件"
              loading={uploadingKind === 'attachment'}
              disabled={uploading}
              onPress={() => void handleUploadAttachment()}
            />
            <ActionButton
              label="公开展示图"
              accessibilityLabel="上传公开展示图，可公开访问"
              variant="secondary"
              loading={uploadingKind === 'display'}
              disabled={uploading}
              onPress={() => void handleUploadDisplayImage()}
            />
            {lastDisplayUrl && (
              <View style={[styles.metaBox, { backgroundColor: colors.backgroundElement }]}>
                <ThemedText type="caption" themeColor="textSecondary">
                  最近上传的公开展示图地址：
                </ThemedText>
                <ThemedText type="code" selectable>
                  {lastDisplayUrl}
                </ThemedText>
              </View>
            )}
          </View>
        </BottomSheet>
      )}

      {detailId && (
        <BottomSheet
          title="文件详情"
          close={() => {
            detailRequest.current += 1;
            void stopNativeAudio();
            setAudioPlaying(false);
            setDetailId(null);
            setDetailData(null);
            setDetailError('');
            setPreviewData(null);
            setPreviewError('');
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
                <DetailRow label="文件名称" value={detailData.originalName} />
                <DetailRow label="类型">
                  <AdminBadge label={detailData.publicImage ? '公开展示图' : '普通附件'} tone={detailData.publicImage ? 'teal' : 'blue'} />
                </DetailRow>
                <DetailRow label="用途" value={formatFileUsage(detailData.usages, detailData.publicImage)} />
                <DetailRow label="文件 ID" value={detailData.fileId} mono />
                <DetailRow label="上传者 ID" value={detailData.uploaderId} mono />
                <DetailRow label="MIME" value={detailData.mimeType} mono />
                <DetailRow label="大小" value={formatFileSize(detailData.sizeBytes)} mono />
                <DetailRow label="存储名" value={detailData.storedName} mono />
                <DetailRow label="存储类型">
                  <AdminBadge label={detailData.storageType} tone={storageTones.get(detailData.storageType)} />
                </DetailRow>
                {!!detailData.createTime && (
                  <DetailRow label="上传时间" value={new Date(detailData.createTime).toLocaleString('zh-CN', { hour12: false })} mono />
                )}
              </DetailCard>

              {detailData.mimeType.startsWith('audio/') ? (
                <ActionButton
                  label={audioPreviewLabel}
                  variant={audioPlaying || previewLoading ? 'danger' : 'primary'}
                  onPress={() => void toggleAudioPreview()}
                />
              ) : !previewData && !previewLoading && !previewError && (
                <ActionButton
                  label="流式读取并预览原文件"
                  variant="secondary"
                  onPress={() => void loadStreamPreview(detailData.fileId)}
                />
              )}

              {previewLoading && !detailData.mimeType.startsWith('audio/') && (
                <View style={styles.loadingBox}>
                  <ActivityIndicator color={colors.text} />
                  <ThemedText type="caption" themeColor="textSecondary">
                    正在按实际 MIME 流式读取…
                  </ThemedText>
                </View>
              )}

              {!!previewError && (
                <ResourceErrorCard message={previewError} onRetry={() => void loadStreamPreview(detailData.fileId)} />
              )}

              {previewData && (
                <View style={[styles.previewBox, { borderColor: colors.hairline }]}>
                  <ThemedText type="caption" themeColor="textMuted">
                    已流式读取：{previewData.mimeType}（{formatFileSize(previewData.sizeBytes)}）
                  </ThemedText>
                  {previewData.mimeType.startsWith('image/') && (
                    <Image source={{ uri: previewData.localUri }} style={styles.previewImage} contentFit="contain" />
                  )}
                  {previewData.textPreview !== null && (
                    <ScrollView style={styles.textPreviewScroll} nestedScrollEnabled>
                      <ThemedText type="code" style={styles.textPreview}>
                        {previewData.textPreview}
                      </ThemedText>
                    </ScrollView>
                  )}
                </View>
              )}

              {canDelete && (
                <ActionButton
                  label="删除文件"
                  variant="danger"
                  disabled={batchBusy}
                  onPress={() => setConfirmDeleteIds([detailData.fileId])}
                />
              )}
            </View>
          ) : null}
        </BottomSheet>
      )}

      {confirmDeleteIds && (
        <BottomSheet hideCloseButton title="删除文件" compact close={() => setConfirmDeleteIds(null)}>
          <View style={[styles.warnBox, { backgroundColor: colors.dangerSoft, borderColor: colors.dangerBorder }]}>
            <ThemedText type="small" themeColor="danger">
              确认删除选中的 {confirmDeleteIds.length} 个文件？未被引用的文件将被永久清理，仍被文章、音乐或站点资料引用的受保护文件将被跳过并逐项回显原因。
            </ThemedText>
          </View>
          <View style={styles.sheetActions}>
            <ActionButton label="取消" variant="secondary" onPress={() => setConfirmDeleteIds(null)} style={styles.sheetBtn} />
            <ActionButton label="确认删除" variant="danger" onPress={() => void executeBatchDelete()} style={styles.sheetBtn} />
          </View>
        </BottomSheet>
      )}

      {deleteResults && (
        <BottomSheet title="文件批删逐项结果" compact close={() => setDeleteResults(null)}>
          <View style={styles.detailStack}>
            {deleteResults.map((item) => {
              const ok = item.httpStatus === 200 && item.code === 'OK';
              return (
                <View
                  key={item.id}
                  style={[
                    styles.resultRow,
                    {
                      backgroundColor: ok ? colors.backgroundElement : colors.dangerSoft,
                      borderColor: ok ? colors.hairline : colors.dangerBorder,
                    },
                  ]}>
                  <View style={styles.rowBetween}>
                    <ThemedText type="smallBold">文件 #{item.id}</ThemedText>
                    <AdminBadge label={ok ? '已删除' : `${item.httpStatus} ${item.code}`} tone={ok ? 'success' : 'danger'} />
                  </View>
                  <ThemedText type="caption" themeColor={ok ? 'textSecondary' : 'danger'}>
                    {item.msg || (ok ? '删除成功' : '删除失败')}
                  </ThemedText>
                </View>
              );
            })}
            <ActionButton label="知道了" onPress={() => setDeleteResults(null)} />
          </View>
        </BottomSheet>
      )}

    </AdminScreen>
    <ToastPill message={notice?.text} tone={notice?.tone} />
    </>
  );
}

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
  itemTitle: {
    fontSize: 15.5,
    fontWeight: '600',
  },
  loadingBox: {
    paddingVertical: 20,
    alignItems: 'center',
    gap: 8,
  },
  detailStack: {
    gap: 12,
  },
  metaBox: {
    borderRadius: Radii.control,
    padding: 12,
    gap: 6,
  },
  previewBox: {
    borderRadius: Radii.control,
    borderWidth: 1,
    padding: 12,
    gap: 10,
  },
  previewImage: {
    width: '100%',
    height: 180,
    borderRadius: 8,
  },
  textPreviewScroll: {
    maxHeight: 160,
  },
  textPreview: {
    fontSize: 12.5,
    lineHeight: 19,
  },
  fieldGroup: {
    gap: 6,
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
  resultRow: {
    borderRadius: Radii.control,
    borderWidth: 1,
    padding: 12,
    gap: 4,
  },
  sheetActions: {
    flexDirection: 'row',
    gap: 8,
    marginTop: 4,
  },
  sheetBtn: {
    flex: 1,
  },
});
