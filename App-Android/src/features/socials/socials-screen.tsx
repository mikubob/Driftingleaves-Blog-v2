import { router, useFocusEffect } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Pressable, StyleSheet, TextInput, useColorScheme, View } from 'react-native';

import { pickAdminFile, uploadDisplayImage } from '@/api/file';
import {
  batchDeleteSocialLinks,
  batchUpdateSocialLinkStatus,
  createSocialLink,
  prepareSocialLinkBatchItems,
  readSocialLinkDetail,
  readSocialLinks,
  readSocialLinkSortOrder,
  saveSocialLinkSortOrder,
  updateSocialLink,
  type SocialLinkItem,
  type SocialStatus,
} from '@/api/social';
import { AdminBadge } from '@/components/admin-badge';
import { AdminScreen } from '@/components/admin-screen';
import { BottomSheet } from '@/components/bottom-sheet';
import { DetailCard, DetailRow } from '@/components/detail-card';
import { ElasticSwitch } from '@/components/elastic-switch';
import { ManualOrderSheet } from '@/components/manual-order-sheet';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ResourceEmptyCard, ResourceErrorCard, ResourceListSkeleton, type ResourcePageError } from '@/components/resource-state-view';
import { SegmentedControl } from '@/components/segmented-control';
import { SelectionBar, SelectionCheckbox, selectionCardStyle, type SelectionAction } from '@/components/selection-bar';
import { ThemedText } from '@/components/themed-text';
import { ToolbarButton } from '@/components/toolbar-button';
import { ToastPill, type ToastTone } from '@/components/toast-pill';
import { DASHBOARD_HREF } from '@/constants/routes';
import { cardShadow, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { useUploadProgress } from '@/hooks/use-upload-progress';
import { FileUploadProgress } from '@/components/file-upload-progress';
import { IconPreview } from '@/components/icon-preview';
import { isSessionEnded, SessionError, sessionErrorText } from '@/lib/api-client';
import { canBrowseSocials, hasAllScope, hasPermission, useSession } from '@/session/session';

type StatusTab = 'all' | '1' | '0';

/** 解析排序权重输入，留空返回 0，非法或超出 32 位有符号整数范围返回 null。 */
function parseSortOrder(raw: string): number | null {
  const trimmed = raw.trim();
  if (!trimmed) return 0;
  if (!/^-?\d+$/.test(trimmed)) return null;
  const num = Number(trimmed);
  if (!Number.isSafeInteger(num) || num < -2147483648 || num > 2147483647) return null;
  return num;
}

/** 社交链接管理页面，支持状态分段筛选、搜索、详情查看、新建编辑、排序及批量操作。 */
export default function SocialsScreen() {
  const colors = useTheme();
  const isDark = useColorScheme() === 'dark';
  const { state, restore } = useSession();
  const account = state.phase === 'ready' && canBrowseSocials(state.account) ? state.account : undefined;
  const generation = account?.generation;

  const canCreate = !!account && hasAllScope(account, 'home:social:create');
  const canUpdate = !!account && hasAllScope(account, 'home:social:update');
  const canDelete = !!account && hasAllScope(account, 'home:social:delete');
  const canUpload = !!account && hasPermission(account, 'blog:file:upload');

  const [search, setSearch] = useState('');
  const [keyword, setKeyword] = useState('');
  const [statusTab, setStatusTab] = useState<StatusTab>('all');

  const [rows, setRows] = useState<SocialLinkItem[]>([]);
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

  const [detailId, setDetailId] = useState<string | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detailError, setDetailError] = useState('');
  const [detailData, setDetailData] = useState<{ social: SocialLinkItem; revision: string } | null>(null);

  const [editorMode, setEditorMode] = useState<'create' | 'edit' | null>(null);
  const [editId, setEditId] = useState<string | null>(null);
  const [editRevision, setEditRevision] = useState<string | null>(null);
  const [initialStatus, setInitialStatus] = useState<SocialStatus>(1);
  const [nameInput, setNameInput] = useState('');
  const [urlInput, setUrlInput] = useState('');
  const [iconInput, setIconInput] = useState('');
  const [sortInput, setSortInput] = useState('0');
  const [statusInput, setStatusInput] = useState<SocialStatus>(1);
  const [uploadingIcon, setUploadingIcon] = useState(false);
  const { progress, trackUpload } = useUploadProgress();
  const [formError, setFormError] = useState('');
  const [formConflict, setFormConflict] = useState(false);
  const [saving, setSaving] = useState(false);

  const [notice, setNotice] = useState<{ text: string; tone: ToastTone }>();
  const requestNumber = useRef(0);
  const detailRequest = useRef(0);
  const paging = useRef(false);

  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(() => setNotice(undefined), 3800);
    return () => clearTimeout(timer);
  }, [notice]);

  const canAnyBatch = canUpdate || canDelete;
  const activeSelecting = canAnyBatch && selecting;

  /** 按当前状态分段与关键词分页加载社交链接列表。 */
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
        // 2. 请求社交链接分页接口，仅在仍是最新请求时更新列表状态。
        const statusFilter: SocialStatus | null = statusTab === 'all' ? null : (Number(statusTab) as SocialStatus);
        const result = await readSocialLinks(generation, {
          page: nextPage,
          pageSize: 20,
          keyword: keyword || undefined,
          status: statusFilter,
        });
        if (attempt !== requestNumber.current) return;
        setRows((current) => (nextPage === 1 ? result.records : [...current, ...result.records]));
        if (nextPage === 1) {
          const loadedIds = new Set(result.records.map((row) => row.socialId));
          setSelectedIds((current) => current.length ? current.filter((id) => loadedIds.has(id)) : current);
        }
        setTotal(result.total);
        setPage(result.page);
        setTotalPages(Number(result.totalPages));
      } catch (failure) {
        // 3. 会话失效时触发恢复，其余错误展示在列表错误卡片中。
        if (attempt !== requestNumber.current) return;
        if (isSessionEnded(failure)) void restore();
        else setError({ message: sessionErrorText(failure, '社交链接加载失败'), page: nextPage, pullRefresh });
      } finally {
        if (attempt === requestNumber.current) {
          paging.current = false;
          setLoading(false);
          setRefreshing(false);
        }
      }
    },
    [generation, keyword, restore, statusTab],
  );

  useFocusEffect(
    useCallback(() => {
      void load(1);
      return () => {
        requestNumber.current += 1;
        detailRequest.current += 1;
        paging.current = false;
      };
    }, [load]),
  );

  /** 重置分页与多选状态，并使进行中的旧请求失效。 */
  function resetPaging() {
    requestNumber.current += 1;
    paging.current = false;
    setRows([]);
    setPage(0);
    setTotalPages(0);
    setSelectedIds([]);
  }

  /** 提交平台名称搜索词并重置分页。 */
  function submitSearch() {
    const text = search.trim();
    if (text === keyword) return;
    resetPaging();
    setKeyword(text);
  }

  /** 切换顶部状态分段筛选并重置分页。 */
  function switchTab(next: StatusTab) {
    if (next === statusTab) return;
    resetPaging();
    setStatusTab(next);
  }

  /** 切换单条社交链接的选中状态。 */
  function toggleSelect(id: string) {
    setSelectedIds((prev) => (prev.includes(id) ? prev.filter((item) => item !== id) : [...prev, id]));
  }

  /** 打开社交链接详情抽屉并拉取最新详情与并发版本号。 */
  async function openDetail(socialId: string) {
    if (!generation) return;
    // 1. 递增详情请求序号并重置旧详情状态。
    const attempt = ++detailRequest.current;
    setDetailId(socialId);
    setDetailLoading(true);
    setDetailError('');
    setDetailData(null);
    try {
      // 2. 拉取社交链接详情，忽略已过期的并发响应。
      const result = await readSocialLinkDetail(generation, socialId);
      if (attempt !== detailRequest.current) return;
      setDetailData(result);
    } catch (failure) {
      if (attempt !== detailRequest.current) return;
      if (isSessionEnded(failure)) {
        setDetailId(null);
        void restore();
      } else {
        setDetailError(sessionErrorText(failure, '社交链接详情加载失败'));
      }
    } finally {
      if (attempt === detailRequest.current) setDetailLoading(false);
    }
  }

  /** 打开新建社交链接表单并初始化默认字段。 */
  function openCreate() {
    setEditorMode('create');
    setEditId(null);
    setEditRevision(null);
    setInitialStatus(1);
    setNameInput('');
    setUrlInput('');
    setIconInput('');
    setSortInput('0');
    setStatusInput(1);
    setFormError('');
    setFormConflict(false);
  }

  /** 根据详情快照与版本号打开社交链接编辑表单。 */
  function openEditFromDetail(data: { social: SocialLinkItem; revision: string }) {
    setDetailId(null);
    setEditorMode('edit');
    setEditId(data.social.socialId);
    setEditRevision(data.revision);
    setInitialStatus(data.social.status);
    setNameInput(data.social.name);
    setUrlInput(data.social.url);
    setIconInput(data.social.icon ?? '');
    setSortInput(String(data.social.sortOrder));
    setStatusInput(data.social.status);
    setFormError('');
    setFormConflict(false);
  }

  /** 发生 412 版本冲突后重新读取最新社交链接版本，可选保留输入或重置表单。 */
  async function reloadEditVersion(keepInputs: boolean) {
    if (!generation || !editId) return;
    try {
      // 1. 拉取服务端最新版本并更新本地版本号与初始状态基准。
      const latest = await readSocialLinkDetail(generation, editId);
      setEditRevision(latest.revision);
      setInitialStatus(latest.social.status);
      // 2. 非保留输入模式下用服务端字段重置表单，随后清除冲突提示。
      if (!keepInputs) {
        setNameInput(latest.social.name);
        setUrlInput(latest.social.url);
        setIconInput(latest.social.icon ?? '');
        setSortInput(String(latest.social.sortOrder));
        setStatusInput(latest.social.status);
      }
      setFormConflict(false);
      setFormError('');
      setNotice({
        text: keepInputs ? '已同步最新版本并保留当前输入' : '已重置为服务端最新内容',
        tone: 'neutral',
      });
    } catch (failure) {
      if (isSessionEnded(failure)) {
        setEditorMode(null);
        void restore();
      } else {
        setFormError(sessionErrorText(failure, '重新读取最新版本失败'));
      }
    }
  }

  /** 选择本地图片并上传为社交链接图标，回填图标地址输入框。 */
  async function pickAndUploadIcon() {
    if (!generation || uploadingIcon || saving) return;
    setFormError('');
    try {
      // 1. 调起系统图片选择器，用户取消时直接返回。
      const picked = await pickAdminFile(generation, 'image');
      if (!picked) return;
      // 2. 上传公开展示图并回填图标输入框。
      setUploadingIcon(true);
      const uploadedUrl = await trackUpload(picked.name, (onProgress) =>
        uploadDisplayImage(generation, picked.uri, 'ICON', onProgress),
      );
      setIconInput(uploadedUrl);
      setNotice({ text: '图标已上传，保存后生效', tone: 'success' });
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setFormError(sessionErrorText(failure, '图标上传失败'));
    } finally {
      setUploadingIcon(false);
    }
  }

  /** 校验并提交社交链接表单；编辑时若展示状态变化则使用最新版本号同步调用状态接口。 */
  async function submitEditor() {
    if (!generation || !editorMode || saving || uploadingIcon) return;
    // 1. 校验平台名称、链接地址与排序权重。
    const name = nameInput.trim();
    const url = urlInput.trim();
    const sortOrder = parseSortOrder(sortInput);
    if (!name || name.length > 64) {
      setFormError('平台名称不能为空，且不超过 64 字');
      return;
    }
    if (!url || url.length > 2048) {
      setFormError('链接地址不能为空');
      return;
    }
    if (sortOrder === null) {
      setFormError('排序须为有效整数');
      return;
    }

    // 2. 按模式创建或更新资料，编辑模式下状态变化时自动续接状态更新接口。
    setFormError('');
    setSaving(true);
    try {
      if (editorMode === 'create') {
        await createSocialLink(generation, {
          name,
          icon: iconInput.trim() || null,
          url,
          sortOrder,
          status: statusInput,
        });
        setEditorMode(null);
        setNotice({ text: '社交链接已创建', tone: 'success' });
        resetPaging();
        void load(1);
      } else if (editId && editRevision) {
        const saved = await updateSocialLink(generation, editId, editRevision, {
          name,
          icon: iconInput.trim() || null,
          url,
          sortOrder,
        });
        setEditRevision(saved.revision);
        if (statusInput !== initialStatus) {
          await batchUpdateSocialLinkStatus(generation, [{ id: editId, revision: saved.revision }], statusInput);
          setInitialStatus(statusInput);
        }
        setEditorMode(null);
        setNotice({ text: '社交链接已保存', tone: 'success' });
        resetPaging();
        void load(1);
      }
    } catch (failure) {
      // 3. 区分会话失效、412 版本冲突与普通保存错误。
      if (isSessionEnded(failure)) {
        setEditorMode(null);
        void restore();
      } else if (failure instanceof SessionError && (failure.status === 412 || failure.code === 'REVISION_CONFLICT')) {
        setFormConflict(true);
        setFormError('该社交链接已被其他端修改，请读取最新版本后重新保存。');
      } else {
        setFormError(sessionErrorText(failure, '保存社交链接失败'));
      }
    } finally {
      setSaving(false);
    }
  }

  /** 批量更新指定社交链接的展示状态，提交前先补齐最新版本号。 */
  async function runBatchStatus(ids: string[], nextStatus: SocialStatus) {
    if (!generation || batchBusy || ids.length === 0) return;
    setBatchBusy(true);
    try {
      // 1. 拉取待更新记录的最新版本号并提交批量状态更新。
      const items = await prepareSocialLinkBatchItems(generation, ids);
      await batchUpdateSocialLinkStatus(generation, items, nextStatus);
      // 2. 清理多选与详情抽屉，提示结果并重新加载列表。
      setSelectedIds([]);
      setSelecting(false);
      setDetailId(null);
      setNotice({ text: `已将 ${ids.length} 条社交链接设为${nextStatus === 1 ? '展示中' : '已隐藏'}`, tone: 'success' });
      resetPaging();
      void load(1);
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setNotice({ text: sessionErrorText(failure, '状态变更失败'), tone: 'error' });
    } finally {
      setBatchBusy(false);
    }
  }

  /** 执行确认后的社交链接批量删除，并同步清理多选与详情状态。 */
  async function executeDelete(ids: string[]) {
    if (!generation || batchBusy || ids.length === 0) return;
    setBatchBusy(true);
    try {
      // 1. 获取待删除记录的最新版本号并执行批量删除。
      const items = await prepareSocialLinkBatchItems(generation, ids);
      await batchDeleteSocialLinks(generation, items);
      // 2. 关闭确认弹窗与详情抽屉、清理多选并重新加载列表。
      setConfirmDeleteIds(null);
      setSelectedIds([]);
      setSelecting(false);
      setDetailId(null);
      setNotice({ text: `已删除 ${ids.length} 条社交链接`, tone: 'success' });
      resetPaging();
      void load(1);
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setNotice({ text: sessionErrorText(failure, '删除社交链接失败'), tone: 'error' });
    } finally {
      setBatchBusy(false);
    }
  }

  if (!account) return null;

  const allVisibleSelected = rows.length > 0 && rows.every((row) => selectedIds.includes(row.socialId));
  const selectionActions: SelectionAction[] = [
    ...(canUpdate
      ? [
          { key: 'show', label: '展示', variant: 'success' as const, onPress: () => void runBatchStatus(selectedIds, 1) },
          { key: 'hide', label: '隐藏', variant: 'warning' as const, onPress: () => void runBatchStatus(selectedIds, 0) },
        ]
      : []),
    ...(canDelete
      ? [{ key: 'delete', label: '删除', variant: 'danger' as const, onPress: () => setConfirmDeleteIds([...selectedIds]) }]
      : []),
  ];

  return (
    <>
      <AdminScreen
        title="社交链接"
        leading={
          <PressableScale
            accessibilityRole="button"
            accessibilityLabel="返回"
            onPress={() => (router.canGoBack() ? router.back() : router.replace(DASHBOARD_HREF))}
            style={styles.backBtn}>
            <SymbolView
              name={{ ios: 'chevron.left', android: 'arrow_back' }}
              size={20}
              tintColor={colors.text}
              accessible={false}
            />
          </PressableScale>
        }
        accessory={
          <View style={styles.headerActions}>
            {canUpdate ? (
              <PressableScale
                accessibilityRole="button"
                accessibilityLabel="调整顺序"
                onPress={() => setOrderOpen(true)}
                style={[styles.iconBtn, { backgroundColor: colors.backgroundElement }]}>
                <SymbolView
                  name={{ ios: 'arrow.up.arrow.down', android: 'swap_vert' }}
                  size={18}
                  tintColor={colors.text}
                  accessible={false}
                />
              </PressableScale>
            ) : null}
            {canAnyBatch ? (
              <ToolbarButton
                icon={activeSelecting ? 'close' : 'select'}
                label={activeSelecting ? '退出多选' : '多选'}
                active={activeSelecting}
                onPress={() => {
                  setSelecting((v) => !v);
                  setSelectedIds([]);
                }}
              />
            ) : null}
            {canCreate ? (
              <PressableScale
                accessibilityRole="button"
                accessibilityLabel="新建社交链接"
                onPress={openCreate}
                style={[styles.iconBtn, { backgroundColor: colors.action }]}>
                <SymbolView
                  name={{ ios: 'plus', android: 'add' }}
                  size={18}
                  tintColor={colors.actionText}
                  accessible={false}
                />
              </PressableScale>
            ) : null}
          </View>
        }
        refreshing={refreshing}
        onRefresh={() => {
          paging.current = false;
          void load(1, true);
        }}>
        <ThemedText type="small" themeColor="textSecondary">
          共 {total} 条
        </ThemedText>

        {activeSelecting ? (
          <SelectionBar
            selectedCount={selectedIds.length}
            allVisibleSelected={allVisibleSelected}
            busy={batchBusy}
            actions={selectionActions}
            onToggleSelectAll={() =>
              setSelectedIds(allVisibleSelected ? [] : rows.map((row) => row.socialId))
            }
            onExit={() => {
              setSelecting(false);
              setSelectedIds([]);
            }}
          />
        ) : null}

      <SegmentedControl<StatusTab>
        value={statusTab}
        onChange={switchTab}
        options={[
          { value: 'all', label: '全部' },
          { value: '1', label: '展示中' },
          { value: '0', label: '已隐藏' },
        ]}
      />

      <View style={[styles.searchRow, { backgroundColor: colors.surface, borderColor: colors.hairline }]}>
        <TextInput
          value={search}
          onChangeText={setSearch}
          onSubmitEditing={submitSearch}
          returnKeyType="search"
          placeholder="搜索平台名称"
          placeholderTextColor={colors.textMuted}
          style={[styles.searchInput, { color: colors.text }]}
        />
        {search ? (
          <Pressable
            onPress={() => {
              setSearch('');
              if (keyword) {
                resetPaging();
                setKeyword('');
              }
            }}>
            <ThemedText type="small" themeColor="textMuted">
              清除
            </ThemedText>
          </Pressable>
        ) : null}
        <PressableScale onPress={submitSearch} style={[styles.searchBtn, { backgroundColor: colors.backgroundElement }]}>
          <ThemedText type="small">搜索</ThemedText>
        </PressableScale>
      </View>

      {loading && rows.length === 0 ? <ResourceListSkeleton count={4} /> : null}
      {!loading && error ? <ResourceErrorCard message={error.message} onRetry={() => void load(error.page, error.pullRefresh)} /> : null}
      {!loading && !error && rows.length === 0 ? (
        <ResourceEmptyCard icon={{ ios: 'square.and.arrow.up', android: 'share' }} title="暂无社交链接" />
      ) : null}

      {rows.length > 0 ? (
        <View style={styles.list}>
          {rows.map((item) => {
            const selected = selectedIds.includes(item.socialId);
            return (
              <PressableScale
                key={item.socialId}
                accessibilityRole="button"
                onPress={() => (activeSelecting ? toggleSelect(item.socialId) : void openDetail(item.socialId))}
                onLongPress={() => {
                  if (!canAnyBatch) return;
                  setSelecting(true);
                  toggleSelect(item.socialId);
                }}
                style={[
                  styles.card,
                  selectionCardStyle(colors, selected),
                  cardShadow(isDark),
                ]}>
                <View style={styles.cardTop}>
                  {activeSelecting ? <SelectionCheckbox selected={selected} /> : null}
                  <View style={styles.cardTitleWrap}>
                    <ThemedText type="smallBold" numberOfLines={1}>
                      {item.name}
                    </ThemedText>
                    <ThemedText type="small" themeColor="textSecondary" numberOfLines={1}>
                      {item.url}
                    </ThemedText>
                  </View>
                  <AdminBadge
                    label={item.status === 1 ? '展示中' : '已隐藏'}
                    tone={item.status === 1 ? 'success' : 'neutral'}
                    pill
                  />
                </View>
                <View style={styles.cardFooter}>
                  <ThemedText type="small" themeColor="textMuted">
                    排序：{item.sortOrder}
                  </ThemedText>
                  <IconPreview value={item.icon} compact />
                </View>
              </PressableScale>
            );
          })}
        </View>
      ) : null}

      {page < totalPages && !loading ? (
        <ActionButton label="加载更多" variant="secondary" onPress={() => void load(page + 1)} />
      ) : null}

      {detailId ? (
        <BottomSheet title="社交链接详情" close={() => setDetailId(null)}>
          {detailLoading ? (
            <View style={styles.centerBox}>
              <ActivityIndicator color={colors.text} />
            </View>
          ) : detailError ? (
            <ResourceErrorCard message={detailError} onRetry={() => void openDetail(detailId)} />
          ) : detailData ? (
            <View style={styles.detailBody}>
              <DetailCard>
                <DetailRow label="平台名称" value={detailData.social.name} />
                <DetailRow label="链接地址" value={detailData.social.url} />
                <DetailRow label="图标键 / 地址">
                  <IconPreview value={detailData.social.icon} showValue />
                </DetailRow>
                <DetailRow label="排序权重" value={detailData.social.sortOrder} mono />
                <DetailRow label="展示状态">
                  <AdminBadge
                    label={detailData.social.status === 1 ? '展示中' : '已隐藏'}
                    tone={detailData.social.status === 1 ? 'success' : 'neutral'}
                    dot
                  />
                </DetailRow>
              </DetailCard>
              <View style={styles.detailActions}>
                {canUpdate ? (
                  <ActionButton label="编辑" onPress={() => openEditFromDetail(detailData)} />
                ) : null}
                {canUpdate ? (
                  <ActionButton
                    label={detailData.social.status === 1 ? '设为隐藏' : '设为展示'}
                    variant={detailData.social.status === 1 ? 'warning' : 'success'}
                    onPress={() =>
                      void runBatchStatus([detailData.social.socialId], detailData.social.status === 1 ? 0 : 1)
                    }
                    disabled={batchBusy}
                  />
                ) : null}
                {canDelete ? (
                  <ActionButton
                    label="删除社交链接"
                    variant="danger"
                    onPress={() => setConfirmDeleteIds([detailData.social.socialId])}
                    disabled={batchBusy}
                  />
                ) : null}
              </View>
            </View>
          ) : null}
        </BottomSheet>
      ) : null}

      {editorMode ? (
        <BottomSheet
          title={editorMode === 'create' ? '新建社交链接' : '编辑社交链接'}
          dismissDisabled={saving || uploadingIcon}
          close={() => setEditorMode(null)}>
          <View style={styles.form}>
            <View style={styles.field}>
              <ThemedText type="small" themeColor="textSecondary">
                平台名称 *
              </ThemedText>
              <TextInput
                value={nameInput}
                onChangeText={setNameInput}
                editable={!saving}
                maxLength={64}
                placeholder="例如：GitHub"
                placeholderTextColor={colors.textMuted}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            <View style={styles.field}>
              <ThemedText type="small" themeColor="textSecondary">
                链接地址（HTTP / HTTPS / mailto）*
              </ThemedText>
              <TextInput
                value={urlInput}
                onChangeText={setUrlInput}
                editable={!saving}
                maxLength={2048}
                autoCapitalize="none"
                placeholder="https://github.com/..."
                placeholderTextColor={colors.textMuted}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            <View style={styles.field}>
              <View style={styles.labelActionRow}>
                <ThemedText type="small" themeColor="textSecondary">
                  图标键或图片地址
                </ThemedText>
                {canUpload ? (
                  <Pressable onPress={() => void pickAndUploadIcon()} disabled={uploadingIcon || saving}>
                    <ThemedText type="small" style={{ color: colors.text }}>
                      {uploadingIcon ? '上传中…' : '上传图标'}
                    </ThemedText>
                  </Pressable>
                ) : null}
              </View>
              <FileUploadProgress progress={progress} />
              <IconPreview value={iconInput} />
              <TextInput
                value={iconInput}
                onChangeText={setIconInput}
                editable={!saving && !uploadingIcon}
                maxLength={2048}
                autoCapitalize="none"
                placeholder="图标键名或展示图 URL"
                placeholderTextColor={colors.textMuted}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            <View style={styles.field}>
              <ThemedText type="small" themeColor="textSecondary">
                排序
              </ThemedText>
              <TextInput
                value={sortInput}
                onChangeText={setSortInput}
                editable={!saving}
                keyboardType="numbers-and-punctuation"
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            <View style={[styles.switchRow, { borderColor: colors.hairline }]}>
              <ThemedText type="smallBold">展示链接</ThemedText>
              <ElasticSwitch
                value={statusInput === 1}
                onValueChange={(next) => setStatusInput(next ? 1 : 0)}
                disabled={saving}
                accessibilityLabel="展示链接"
              />
            </View>

            {formError ? (
              <ThemedText type="small" style={{ color: colors.danger }}>
                {formError}
              </ThemedText>
            ) : null}

            {formConflict ? (
              <View style={styles.conflictActions}>
                <ActionButton
                  label="读取最新并保留输入"
                  variant="secondary"
                  onPress={() => void reloadEditVersion(true)}
                  disabled={saving}
                />
                <ActionButton
                  label="放弃修改并重置"
                  variant="ghost"
                  onPress={() => void reloadEditVersion(false)}
                  disabled={saving}
                />
              </View>
            ) : null}

            <ActionButton
              label={saving ? '保存中…' : '保存社交链接'}
              onPress={() => void submitEditor()}
              disabled={saving || uploadingIcon}
            />
          </View>
        </BottomSheet>
      ) : null}

      {confirmDeleteIds ? (
        <BottomSheet
          title="确认删除社交链接"
          compact
          dismissDisabled={batchBusy}
          close={() => setConfirmDeleteIds(null)}>
          <View style={styles.confirmBox}>
            <ThemedText type="small" themeColor="textSecondary">
              确认删除已选中的 {confirmDeleteIds.length} 条社交链接？删除后不可恢复。
            </ThemedText>
            <ActionButton
              label={batchBusy ? '删除中…' : `确认删除（${confirmDeleteIds.length} 条）`}
              variant="danger"
              onPress={() => void executeDelete(confirmDeleteIds)}
              disabled={batchBusy}
            />
          </View>
        </BottomSheet>
      ) : null}

      {orderOpen && generation ? (
        <ManualOrderSheet
          title="调整社交链接顺序"
          generation={generation}
          loadOrder={readSocialLinkSortOrder}
          saveOrder={saveSocialLinkSortOrder}
          onSessionEnded={() => {
            setOrderOpen(false);
            void restore();
          }}
          close={() => setOrderOpen(false)}
          onSaved={() => {
            setOrderOpen(false);
            setNotice({ text: '社交链接顺序已保存', tone: 'success' });
            resetPaging();
            void load(1);
          }}
        />
      ) : null}
      </AdminScreen>
      <ToastPill message={notice?.text} tone={notice?.tone} />
    </>
  );
}

const styles = StyleSheet.create({
  backBtn: { width: 40, height: 40, alignItems: 'center', justifyContent: 'center', borderRadius: Radii.control },
  headerActions: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  iconBtn: { width: 48, height: 48, borderRadius: Radii.control, alignItems: 'center', justifyContent: 'center' },
  searchRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
    borderWidth: 1,
    borderRadius: Radii.control,
    paddingHorizontal: 12,
    paddingVertical: 6,
  },
  searchInput: { flex: 1, fontSize: 15, paddingVertical: 6 },
  searchBtn: { paddingHorizontal: 12, paddingVertical: 6, borderRadius: Radii.control },
  list: { gap: 10 },
  card: { borderRadius: Radii.card, borderWidth: 1, padding: 14, gap: 8 },
  cardTop: { flexDirection: 'row', alignItems: 'flex-start', justifyContent: 'space-between', gap: 10 },
  cardTitleWrap: { flex: 1, gap: 2 },
  cardFooter: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 8 },
  centerBox: { paddingVertical: 28, alignItems: 'center' },
  detailBody: { gap: 12, paddingBottom: 16 },
  detailActions: { gap: 8, marginTop: 8 },
  form: { gap: 14, paddingBottom: 16 },
  field: { gap: 6 },
  labelActionRow: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  input: { borderWidth: 1, borderRadius: Radii.control, paddingHorizontal: 12, paddingVertical: 10, fontSize: 15 },
  switchRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    borderWidth: 1,
    borderRadius: Radii.control,
    padding: 12,
  },
  conflictActions: { gap: 8 },
  confirmBox: { gap: 14, paddingBottom: 12 },
});
