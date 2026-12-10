import { ActionRow } from '@/components/action-row';
import { router, useFocusEffect } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Pressable, StyleSheet, TextInput, useColorScheme, View } from 'react-native';

import { pickAdminFile, uploadDisplayImage } from '@/api/file';
import {
  batchDeleteLinks,
  batchUpdateLinkStatus,
  createLink,
  prepareLinkBatchItems,
  readLinkDetail,
  readLinks,
  readLinkSortOrder,
  saveLinkSortOrder,
  updateLink,
  type LinkItem,
  type LinkSource,
  type LinkStatus,
} from '@/api/link';
import { readSystemDictionary } from '@/api/system';
import { AdminBadge, type BadgeTone } from '@/components/admin-badge';
import { AdminScreen } from '@/components/admin-screen';
import { BottomSheet } from '@/components/bottom-sheet';
import { DetailCard, DetailRow } from '@/components/detail-card';
import { FilterDrawer, FilterOptionGroup, SearchableFilterOptions, type FilterOption } from '@/components/filter-drawer';
import { ManualOrderSheet } from '@/components/manual-order-sheet';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ResourceEmptyCard, ResourceErrorCard, ResourceListSkeleton, type ResourcePageError } from '@/components/resource-state-view';
import { SelectionBar, SelectionCheckbox, selectionCardStyle, type SelectionAction } from '@/components/selection-bar';
import { ThemedText } from '@/components/themed-text';
import { ToolbarButton } from '@/components/toolbar-button';
import { ToastPill, type ToastTone } from '@/components/toast-pill';
import { DASHBOARD_HREF } from '@/constants/routes';
import { cardShadow, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { useUploadProgress } from '@/hooks/use-upload-progress';
import { FileUploadProgress } from '@/components/file-upload-progress';
import { ImageUploadField } from '@/components/image-upload-field';
import { apiBaseUrl, isSessionEnded, SessionError, sessionErrorText } from '@/lib/api-client';
import { resolveImageUrl } from '@/lib/image-preview-source';
import { canBrowseLinks, hasPermission, useSession } from '@/session/session';

const statusLabels: Record<LinkStatus, string> = { 0: '待审核', 1: '展示中', 2: '已驳回/下架' };
const statusTones: Record<LinkStatus, BadgeTone> = { 0: 'pending', 1: 'success', 2: 'danger' };
const sourceLabels: Record<LinkSource, string> = { APPLICATION: '用户申请', ADMIN: '后台创建', UNKNOWN: '历史数据' };

/** 友链管理页面，提供搜索筛选、详情查看、新建编辑、状态审核、排序及批量删除功能。 */
export default function LinksScreen() {
  const colors = useTheme();
  const isDark = useColorScheme() === 'dark';
  const { state, restore } = useSession();
  const account = state.phase === 'ready' && canBrowseLinks(state.account) ? state.account : undefined;
  const generation = account?.generation;

  const canCreate = !!account && hasPermission(account, 'blog:link:create');
  const canUpdate = !!account && hasPermission(account, 'blog:link:update');
  const canDelete = !!account && hasPermission(account, 'blog:link:delete');
  const canUpload = !!account && hasPermission(account, 'blog:file:upload');
  const canReadApplicants = !!account && hasPermission(account, 'sys:user:query');

  const [search, setSearch] = useState('');
  const [searchFocused, setSearchFocused] = useState(false);
  const [keyword, setKeyword] = useState('');
  const [statusFilter, setStatusFilter] = useState<LinkStatus | null>(null);
  const [sourceFilter, setSourceFilter] = useState<LinkSource | null>(null);
  const [applicantFilter, setApplicantFilter] = useState('');

  const [filterOpen, setFilterOpen] = useState(false);
  const [draftStatus, setDraftStatus] = useState<LinkStatus | null>(null);
  const [draftSource, setDraftSource] = useState<LinkSource | null>(null);
  const [draftApplicant, setDraftApplicant] = useState('');

  const [rows, setRows] = useState<LinkItem[]>([]);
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
  const [detailData, setDetailData] = useState<{ link: LinkItem; revision: string } | null>(null);

  const [editorMode, setEditorMode] = useState<'create' | 'edit' | null>(null);
  const [editId, setEditId] = useState<string | null>(null);
  const [editRevision, setEditRevision] = useState<string | null>(null);
  const [editInitialStatus, setEditInitialStatus] = useState<LinkStatus>(0);
  const [linkNameInput, setLinkNameInput] = useState('');
  const [urlInput, setUrlInput] = useState('');
  const [avatarInput, setAvatarInput] = useState('');
  const [descInput, setDescInput] = useState('');
  const [sortInput, setSortInput] = useState('0');
  const [statusInput, setStatusInput] = useState<LinkStatus>(0);
  const [applicantIdInput, setApplicantIdInput] = useState('');
  const [applicantDirectory, setApplicantDirectory] = useState<{ generation: string; options: FilterOption<string>[] }>();
  const applicantOptions = applicantDirectory?.generation === generation ? applicantDirectory?.options ?? [] : [];
  const [uploadingAvatar, setUploadingAvatar] = useState(false);
  const { progress, trackUpload } = useUploadProgress();
  const [formError, setFormError] = useState('');
  const [formConflict, setFormConflict] = useState(false);
  const [saving, setSaving] = useState(false);

  const [notice, setNotice] = useState<{ text: string; tone: ToastTone }>();

  const requestNumber = useRef(0);
  const detailRequest = useRef(0);
  const paging = useRef(false);

  useEffect(() => {
    if (!editorMode || !generation || !canReadApplicants) return;
    let active = true;
    void readSystemDictionary(generation, 'users').then((users) => {
      if (!active) return;
      const options = users.flatMap((user) => typeof user.userId === 'string'
        ? [{ value: user.userId, label: `${user.nickname || user.username || user.userId} · ${user.userId}` }]
        : []);
      setApplicantDirectory({ generation, options });
    }).catch((error: unknown) => {
      if (!active) return;
      setApplicantDirectory(undefined);
      if (isSessionEnded(error)) void restore();
    });
    return () => { active = false; };
  }, [canReadApplicants, editorMode, generation, restore]);

  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(() => setNotice(undefined), 3800);
    return () => clearTimeout(timer);
  }, [notice]);

  const canAnyBatch = canUpdate || canDelete;
  const activeSelecting = canAnyBatch && selecting;

  /** 按当前关键词与筛选条件分页加载友链列表。 */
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
        // 2. 请求友链分页接口，仅在仍是最新请求时写入结果。
        const result = await readLinks(generation, {
          page: nextPage,
          pageSize: 20,
          keyword: keyword || undefined,
          status: statusFilter,
          source: sourceFilter,
          applicantId: applicantFilter || undefined,
        });
        if (attempt !== requestNumber.current) return;
        setRows((current) => (nextPage === 1 ? result.records : [...current, ...result.records]));
        if (nextPage === 1) {
          const loadedIds = new Set(result.records.map((row) => row.linkId));
          setSelectedIds((current) => current.length ? current.filter((id) => loadedIds.has(id)) : current);
        }
        setTotal(result.total);
        setPage(result.page);
        setTotalPages(Number(result.totalPages));
      } catch (failure) {
        // 3. 会话失效时触发恢复，其余错误展示在列表错误卡片中。
        if (attempt !== requestNumber.current) return;
        if (isSessionEnded(failure)) void restore();
        else setError({ message: sessionErrorText(failure, '友链加载失败'), page: nextPage, pullRefresh });
      } finally {
        if (attempt === requestNumber.current) {
          paging.current = false;
          setLoading(false);
          setRefreshing(false);
        }
      }
    },
    [applicantFilter, generation, keyword, restore, sourceFilter, statusFilter],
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

  /** 提交搜索关键词并触发重新加载。 */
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

  /** 打开筛选抽屉并同步当前生效的筛选条件到草稿。 */
  function openFilterDrawer() {
    setDraftStatus(statusFilter);
    setDraftSource(sourceFilter);
    setDraftApplicant(applicantFilter);
    setFilterOpen(true);
  }

  /** 应用筛选抽屉中的草稿条件并重新查询列表。 */
  function applyFilter() {
    setFilterOpen(false);
    const applicant = draftApplicant.trim();
    if (draftStatus === statusFilter && draftSource === sourceFilter && applicant === applicantFilter) return;
    clearResults();
    setStatusFilter(draftStatus);
    setSourceFilter(draftSource);
    setApplicantFilter(applicant);
  }

  /** 重置搜索关键词与全部筛选条件。 */
  function resetFilter() {
    setFilterOpen(false);
    setSearch('');
    if (!keyword && statusFilter === null && sourceFilter === null && !applicantFilter) return;
    clearResults();
    setKeyword('');
    setStatusFilter(null);
    setSourceFilter(null);
    setApplicantFilter('');
  }

  /** 打开友链详情抽屉并读取最新详情与并发版本号。 */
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
        // 2. 拉取友链详情，忽略已过期的并发响应。
        const result = await readLinkDetail(generation, id);
        if (attempt !== detailRequest.current) return;
        setDetailData(result);
      } catch (failure) {
        if (attempt !== detailRequest.current) return;
        if (isSessionEnded(failure)) {
          setDetailId(null);
          void restore();
        } else {
          setDetailError(sessionErrorText(failure, '友链详情加载失败'));
        }
      } finally {
        if (attempt === detailRequest.current) {
          setDetailLoading(false);
        }
      }
    },
    [generation, restore],
  );

  /** 打开新建友链表单并初始化默认字段。 */
  function openCreate() {
    setEditorMode('create');
    setEditId(null);
    setEditRevision(null);
    setLinkNameInput('');
    setUrlInput('');
    setAvatarInput('');
    setDescInput('');
    setSortInput('0');
    setStatusInput(0);
    setEditInitialStatus(0);
    setApplicantIdInput('');
    setFormError('');
    setFormConflict(false);
  }

  /** 根据友链详情与版本号打开编辑表单。 */
  function openEdit(link: LinkItem, revision: string) {
    setDetailId(null);
    setEditorMode('edit');
    setEditId(link.linkId);
    setEditRevision(revision);
    setLinkNameInput(link.linkName);
    setUrlInput(link.url);
    setAvatarInput(link.avatar ?? '');
    setDescInput(link.description ?? '');
    setSortInput(String(link.sortOrder));
    setStatusInput(link.status);
    setEditInitialStatus(link.status);
    setApplicantIdInput(link.applicant?.userId ?? '');
    setFormError('');
    setFormConflict(false);
  }

  /** 选择本地图片并上传为友链公开展示头像。 */
  async function pickAndUploadAvatar() {
    if (!generation || !canUpload || uploadingAvatar || saving) return;
    setUploadingAvatar(true);
    setFormError('');
    try {
      const picked = await pickAdminFile(generation, 'image');
      if (!picked) return;
      const publicUrl = await trackUpload(picked.name, (onProgress) =>
        uploadDisplayImage(generation, picked.uri, 'LINK_AVATAR', onProgress),
      );
      setAvatarInput(publicUrl);
      setNotice({ text: '友链头像已上传，保存友链后生效', tone: 'success' });
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setFormError(sessionErrorText(failure, '头像上传失败'));
    } finally {
      setUploadingAvatar(false);
    }
  }

  /** 发生 412 版本冲突后重新读取最新友链版本号，保留当前表单输入。 */
  async function reloadEditRevision() {
    if (!generation || !editId) return;
    setSaving(true);
    try {
      const latest = await readLinkDetail(generation, editId);
      setEditRevision(latest.revision);
      setEditInitialStatus(latest.link.status);
      setFormConflict(false);
      setFormError('');
      setNotice({ text: `已读取最新友链（${latest.link.linkName}），请核对后重新保存`, tone: 'warning' });
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setFormError(sessionErrorText(failure, '重读友链失败'));
    } finally {
      setSaving(false);
    }
  }

  /** 校验并提交友链的新建或编辑表单。 */
  async function submitForm() {
    if (!generation || !editorMode) return;
    // 1. 整理并校验表单字段（名称、网址、排序权重及可选申请人 ID）。
    const linkName = linkNameInput.trim();
    const url = urlInput.trim();
    const avatar = avatarInput.trim() || null;
    const description = descInput.trim() || null;
    const sortOrder = Number(sortInput.trim() || '0');
    const applicantRaw = applicantIdInput.trim();
    if (!linkName || linkName.length > 100) {
      setFormError('请输入 1～100 字的友站名称');
      return;
    }
    if (!url || !/^https?:\/\//i.test(url)) {
      setFormError('请输入有效的 http(s) 友链网址');
      return;
    }
    if (!Number.isInteger(sortOrder) || sortOrder < -2147483648 || sortOrder > 2147483647) {
      setFormError('排序权重须为 32 位整数');
      return;
    }
    if (applicantRaw && !/^[1-9]\d{0,18}$/.test(applicantRaw)) {
      setFormError('绑定账号 ID 须为十进制正整数，留空表示解除/不绑定');
      return;
    }
    const applicantId = applicantRaw ? applicantRaw : null;

    // 2. 按当前模式提交创建或带版本号的更新请求，并刷新列表与详情。
    setSaving(true);
    setFormError('');
    setFormConflict(false);
    try {
      if (editorMode === 'create') {
        const created = await createLink(generation, {
          linkName,
          url,
          avatar,
          description,
          sortOrder,
          status: statusInput,
          applicantId,
        });
        setEditorMode(null);
        setNotice({ text: '友链已创建', tone: 'success' });
        await load(1, true);
        await openDetail(created.linkId);
      } else if (editId && editRevision) {
        const updated = await updateLink(generation, editId, editRevision, {
          linkName,
          url,
          avatar,
          description,
          sortOrder,
          applicantId,
        });
        setEditRevision(updated.revision);
        if (statusInput !== editInitialStatus) {
          await batchUpdateLinkStatus(generation, [{ id: editId, revision: updated.revision }], statusInput);
          setEditInitialStatus(statusInput);
        }
        setEditorMode(null);
        setNotice({ text: '友链已更新', tone: 'success' });
        await load(1, true);
        await openDetail(updated.link.linkId);
      }
    } catch (failure) {
      // 3. 区分会话失效、412 并发冲突与普通保存错误。
      if (isSessionEnded(failure)) {
        setEditorMode(null);
        void restore();
      } else if (failure instanceof SessionError && (failure.status === 412 || failure.code === 'REVISION_CONFLICT')) {
        setFormConflict(true);
        setFormError('该友链已被其他人修改，请重读最新版本后再提交');
      } else {
        setFormError(sessionErrorText(failure, '保存友链失败'));
      }
    } finally {
      setSaving(false);
    }
  }

  /** 批量更新指定友链的展示状态，提交前先补齐每条记录的最新版本号。 */
  async function executeBatchStatus(ids: string[], targetStatus: LinkStatus) {
    if (!generation || ids.length === 0) return;
    const op = requestNumber.current;
    setBatchBusy(true);
    try {
      // 1. 拉取待操作友链的最新版本号并提交批量状态更新。
      const items = await prepareLinkBatchItems(generation, ids, () => op !== requestNumber.current);
      await batchUpdateLinkStatus(generation, items, targetStatus);
      // 2. 清理多选态，按需刷新当前详情并重载列表。
      setNotice({ text: `已将 ${ids.length} 条友链设为“${statusLabels[targetStatus]}”`, tone: 'success' });
      setSelectedIds([]);
      setSelecting(false);
      if (detailId && ids.includes(detailId)) {
        await openDetail(detailId);
      }
      await load(1, true);
    } catch (failure) {
      if (failure instanceof SessionError && failure.code === 'ABORTED') return;
      if (isSessionEnded(failure)) void restore();
      else setNotice({ text: sessionErrorText(failure, '更新友链状态失败'), tone: 'error' });
    } finally {
      setBatchBusy(false);
    }
  }

  /** 执行确认后的友链批量删除，并同步清理详情抽屉与多选状态。 */
  async function executeDelete() {
    if (!generation || !confirmDeleteIds || confirmDeleteIds.length === 0) return;
    const ids = confirmDeleteIds;
    setConfirmDeleteIds(null);
    const op = requestNumber.current;
    setBatchBusy(true);
    try {
      // 1. 获取待删除友链的最新版本号并执行批量删除。
      const items = await prepareLinkBatchItems(generation, ids, () => op !== requestNumber.current);
      await batchDeleteLinks(generation, items);
      // 2. 提示结果、清理多选与已删除详情，再刷新列表。
      setNotice({ text: `已删除 ${ids.length} 条友链`, tone: 'warning' });
      setSelectedIds([]);
      setSelecting(false);
      if (detailId && ids.includes(detailId)) {
        setDetailId(null);
        setDetailData(null);
      }
      await load(1, true);
    } catch (failure) {
      if (failure instanceof SessionError && failure.code === 'ABORTED') return;
      if (isSessionEnded(failure)) void restore();
      else setNotice({ text: sessionErrorText(failure, '删除友链失败'), tone: 'error' });
    } finally {
      setBatchBusy(false);
    }
  }

  const allVisibleSelected = rows.length > 0 && rows.every((row) => selectedIds.includes(row.linkId));

  const selectionActions: SelectionAction[] = [
    ...(canUpdate
      ? [
          {
            key: 'pending',
            label: '设为待审',
            variant: 'secondary' as const,
            onPress: () => void executeBatchStatus([...selectedIds], 0),
          },
          {
            key: 'approve',
            label: '设为展示',
            variant: 'success' as const,
            onPress: () => void executeBatchStatus([...selectedIds], 1),
          },
          {
            key: 'reject',
            label: '驳回/下架',
            variant: 'warning' as const,
            onPress: () => void executeBatchStatus([...selectedIds], 2),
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

  const activeFilterCount =
    (statusFilter !== null ? 1 : 0) + (sourceFilter !== null ? 1 : 0) + (applicantFilter ? 1 : 0);

  if (!account) return null;

  return (
    <>
    <AdminScreen
      title="友链管理"
      leading={
        <PressableScale
          accessibilityRole="button"
          accessibilityLabel="返回"
          onPress={() => (router.canGoBack() ? router.back() : router.replace(DASHBOARD_HREF))}
          style={styles.backButton}>
          <SymbolView name={{ ios: 'chevron.left', android: 'arrow_back' }} size={20} tintColor={colors.text} accessible={false} />
        </PressableScale>
      }
      accessory={
        <View style={styles.headerActions}>
          {canUpdate && (
            <ToolbarButton icon="sort" label="手动排序" onPress={() => setOrderOpen(true)} />
          )}
          {canAnyBatch && (
            <ToolbarButton
              icon={selecting ? 'close' : 'select'}
              label={selecting ? '退出多选' : '多选'}
              active={selecting}
              onPress={() => {
                setSelecting((flag) => !flag);
                setSelectedIds([]);
              }}
            />
          )}
          {canCreate && (
            <ActionButton label="新建" onPress={openCreate} style={styles.compactButton} />
          )}
        </View>
      }
      refreshing={refreshing}
      onRefresh={() => void load(1, true)}>
      <View style={styles.searchRow}>
        <View
          style={[
            styles.searchBar,
            { backgroundColor: colors.surface, borderColor: searchFocused ? colors.selectionBorder : colors.hairline },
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
            accessibilityLabel="搜索友链"
            placeholder="搜索友站名称或网址"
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
          onToggleSelectAll={() => setSelectedIds(allVisibleSelected ? [] : rows.map((row) => row.linkId))}
          onExit={() => {
            setSelecting(false);
            setSelectedIds([]);
          }}
          actions={selectionActions}
        />
      )}

      {!loading && rows.length > 0 && (
        <ThemedText type="caption" themeColor="textMuted">
          共 {total} 条友链
        </ThemedText>
      )}

      {loading && rows.length === 0 && <ResourceListSkeleton label="正在加载友链" />}

      <View style={styles.listStack}>
        {rows.map((row) => {
          const checked = selectedIds.includes(row.linkId);
          return (
            <PressableScale
              key={row.linkId}
              accessibilityRole="button"
              accessibilityLabel={row.linkName}
              accessibilityState={selecting ? { selected: checked } : undefined}
              onPress={() =>
                selecting
                  ? setSelectedIds((cur) => (cur.includes(row.linkId) ? cur.filter((x) => x !== row.linkId) : [...cur, row.linkId]))
                  : void openDetail(row.linkId)
              }
              onLongPress={() => {
                if (!canAnyBatch) return;
                setSelecting(true);
                setSelectedIds((cur) => (cur.includes(row.linkId) ? cur : [...cur, row.linkId]));
              }}
              style={[
                styles.card,
                selectionCardStyle(colors, checked),
                cardShadow(isDark),
              ]}>
              <View style={styles.rowBetween}>
                <View style={styles.tagRow}>
                  {selecting && <SelectionCheckbox selected={checked} />}
                  <AdminBadge label={statusLabels[row.status]} tone={statusTones[row.status]} dot />
                  <AdminBadge label={sourceLabels[row.source] ?? row.source} tone="neutral" />
                </View>
                <SymbolView name={{ ios: 'chevron.right', android: 'chevron_right' }} size={16} tintColor={colors.textMuted} accessible={false} />
              </View>
              <ThemedText style={styles.itemTitle}>{row.linkName}</ThemedText>
              <ThemedText type="code" themeColor="textMuted" numberOfLines={1}>
                {row.url}
              </ThemedText>
              {row.applicant && (
                <ThemedText type="caption" themeColor="textSecondary">
                  绑定账号：{row.applicant.nickname}（ID {row.applicant.userId}）
                </ThemedText>
              )}
            </PressableScale>
          );
        })}
      </View>

      {!loading && error ? <ResourceErrorCard message={error.message} onRetry={() => void load(error.page, error.pullRefresh)} /> : null}
      {!loading && !error && rows.length === 0 && (
        <ResourceEmptyCard icon={{ ios: 'link', android: 'link' }} title="暂无友链" />
      )}
      {!loading && !error && page < totalPages && (
        <ActionButton label="加载更多" variant="secondary" onPress={() => void load(page + 1)} />
      )}

      {filterOpen && (
        <FilterDrawer title="筛选友链" close={() => setFilterOpen(false)} onReset={resetFilter} onApply={applyFilter}>
          <FilterOptionGroup
            label="展示状态"
            value={draftStatus}
            onChange={setDraftStatus}
            options={[
              { label: '全部', value: null },
              { label: '待审核', value: 0 },
              { label: '展示中', value: 1 },
              { label: '已驳回/下架', value: 2 },
            ]}
          />
          <FilterOptionGroup
            label="友链来源"
            value={draftSource}
            onChange={setDraftSource}
            options={[
              { label: '全部', value: null },
              { label: '用户申请', value: 'APPLICATION' },
              { label: '后台创建', value: 'ADMIN' },
              { label: '历史数据', value: 'UNKNOWN' },
            ]}
          />
          <View style={styles.fieldGroup}>
            <ThemedText type="smallBold" themeColor="textSecondary">
              绑定申请人 ID（可选）
            </ThemedText>
            <TextInput
              accessibilityLabel="申请人 ID"
              placeholder="输入十进制用户 ID"
              placeholderTextColor={colors.textMuted}
              keyboardType="number-pad"
              value={draftApplicant}
              onChangeText={setDraftApplicant}
              style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
            />
          </View>
        </FilterDrawer>
      )}

      {detailId && (
        <BottomSheet
          title="友链详情"
          close={() => {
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
                <DetailRow label="友链名称" value={detailData.link.linkName} />
                <DetailRow label="链接地址" value={detailData.link.url} mono />
                <DetailRow label="展示状态">
                  <AdminBadge label={statusLabels[detailData.link.status]} tone={statusTones[detailData.link.status]} dot />
                </DetailRow>
                {!!detailData.link.description && <DetailRow label="描述" value={detailData.link.description} />}
                <DetailRow label="友链 ID" value={detailData.link.linkId} mono />
                <DetailRow label="排序权重" value={detailData.link.sortOrder} mono />
                <DetailRow label="来源" value={sourceLabels[detailData.link.source] ?? detailData.link.source} />
                <DetailRow
                  label="绑定账号"
                  value={detailData.link.applicant
                    ? `${detailData.link.applicant.nickname}（ID ${detailData.link.applicant.userId}）`
                    : '未绑定'}
                />
              </DetailCard>

              <ActionRow style={styles.sheetActionsWrap}>
                {canUpdate && (
                  <ActionButton
                    label="编辑资料/绑定"
                    onPress={() => openEdit(detailData.link, detailData.revision)}
                    style={styles.sheetBtn}
                  />
                )}
                {canUpdate && detailData.link.status !== 0 && (
                  <ActionButton
                    label="设为待审"
                    variant="secondary"
                    disabled={batchBusy}
                    onPress={() => void executeBatchStatus([detailData.link.linkId], 0)}
                    style={styles.sheetBtn}
                  />
                )}
                {canUpdate && detailData.link.status !== 1 && (
                  <ActionButton
                    label="通过并展示"
                    variant="success"
                    disabled={batchBusy}
                    onPress={() => void executeBatchStatus([detailData.link.linkId], 1)}
                    style={styles.sheetBtn}
                  />
                )}
                {canUpdate && detailData.link.status !== 2 && (
                  <ActionButton
                    label="驳回/下架"
                    variant="warning"
                    disabled={batchBusy}
                    onPress={() => void executeBatchStatus([detailData.link.linkId], 2)}
                    style={styles.sheetBtn}
                  />
                )}
                {canDelete && (
                  <ActionButton
                    label="删除"
                    variant="danger"
                    disabled={batchBusy}
                    onPress={() => setConfirmDeleteIds([detailData.link.linkId])}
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
          title={editorMode === 'create' ? '新建友链' : '编辑友链'}
          dismissDisabled={saving || uploadingAvatar}
          close={() => setEditorMode(null)}>
          <View style={styles.formStack}>
            <View style={styles.fieldGroup}>
              <ThemedText type="smallBold" themeColor="textSecondary">
                友站名称
              </ThemedText>
              <TextInput
                accessibilityLabel="友站名称"
                placeholder="例如：示例博客"
                placeholderTextColor={colors.textMuted}
                maxLength={100}
                value={linkNameInput}
                onChangeText={setLinkNameInput}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            <View style={styles.fieldGroup}>
              <ThemedText type="smallBold" themeColor="textSecondary">
                友站网址
              </ThemedText>
              <TextInput
                accessibilityLabel="友站网址"
                placeholder="https://example.com"
                placeholderTextColor={colors.textMuted}
                autoCapitalize="none"
                maxLength={2048}
                value={urlInput}
                onChangeText={setUrlInput}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            <View style={styles.fieldGroup}>
              <ThemedText type="smallBold" themeColor="textSecondary">站点头像 URL（可选）</ThemedText>
              <ImageUploadField
                kind="link"
                uri={resolveImageUrl(avatarInput, apiBaseUrl)}
                uploading={uploadingAvatar}
                uploadDisabled={saving}
                progress={progress}
                notice={formError}
                onUpload={canUpload ? () => void pickAndUploadAvatar() : undefined}
              />
              <FileUploadProgress progress={progress} />
              <TextInput
                accessibilityLabel="头像地址"
                placeholder="https://... 或留空"
                placeholderTextColor={colors.textMuted}
                autoCapitalize="none"
                value={avatarInput}
                onChangeText={setAvatarInput}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            <View style={styles.fieldGroup}>
              <ThemedText type="smallBold" themeColor="textSecondary">
                简介（可选）
              </ThemedText>
              <TextInput
                accessibilityLabel="友站简介"
                placeholder="简短介绍"
                placeholderTextColor={colors.textMuted}
                maxLength={255}
                value={descInput}
                onChangeText={setDescInput}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            {canReadApplicants && applicantOptions.length > 0 ? (
              <SearchableFilterOptions label="绑定申请人账号" options={applicantOptions}
                value={applicantIdInput} onChange={setApplicantIdInput} disabled={saving}
                emptyLabel="不绑定" customCode={/^[1-9]\d{0,18}$/} />
            ) : <View style={styles.fieldGroup}>
              <ThemedText type="smallBold" themeColor="textSecondary">
                绑定申请人账号 ID（可选，填写即绑定指定账号）
              </ThemedText>
              <TextInput
                accessibilityLabel="绑定申请人账号 ID"
                placeholder="留空为后台创建/不绑定"
                placeholderTextColor={colors.textMuted}
                keyboardType="number-pad"
                value={applicantIdInput}
                onChangeText={setApplicantIdInput}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>}
            <View style={styles.fieldGroup}>
              <ThemedText type="smallBold" themeColor="textSecondary">
                排序权重
              </ThemedText>
              <TextInput
                accessibilityLabel="排序权重"
                keyboardType="numbers-and-punctuation"
                value={sortInput}
                onChangeText={setSortInput}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            <FilterOptionGroup
              label={editorMode === 'create' ? '初始状态' : '展示状态'}
              value={statusInput}
              onChange={setStatusInput}
              options={[
                { label: '待审核', value: 0 },
                { label: '展示中', value: 1 },
                { label: '已驳回/下架', value: 2 },
              ]}
            />
            {!!formError && (
              <ThemedText accessibilityRole="alert" type="small" themeColor="danger">
                {formError}
              </ThemedText>
            )}
            <View style={styles.sheetActions}>
              {formConflict ? (
                <ActionButton
                  label="重读最新版本"
                  variant="secondary"
                  loading={saving}
                  disabled={saving}
                  onPress={() => void reloadEditRevision()}
                  style={styles.sheetBtn}
                />
              ) : (
                <ActionButton
                  label="取消"
                  variant="secondary"
                  disabled={saving}
                  onPress={() => setEditorMode(null)}
                  style={styles.sheetBtn}
                />
              )}
              <ActionButton
                label="保存"
                loading={saving}
                disabled={saving || uploadingAvatar}
                onPress={() => void submitForm()}
                style={styles.sheetBtn}
              />
            </View>
          </View>
        </BottomSheet>
      )}

      {orderOpen && generation && (
        <ManualOrderSheet
          title="调整友链顺序"
          generation={generation}
          loadOrder={readLinkSortOrder}
          saveOrder={saveLinkSortOrder}
          onSessionEnded={() => void restore()}
          onSaved={() => {
            setOrderOpen(false);
            setNotice({ text: '友链排序已保存', tone: 'success' });
            void load(1, true);
          }}
          close={() => setOrderOpen(false)}
        />
      )}

      {confirmDeleteIds && (
        <BottomSheet title="删除友链" compact close={() => setConfirmDeleteIds(null)}>
          <View style={[styles.warnBox, { backgroundColor: colors.dangerSoft, borderColor: colors.dangerBorder }]}>
            <ThemedText type="small" themeColor="danger">
              确认删除选中的 {confirmDeleteIds.length} 条友链？删除后不可恢复。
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

const styles = StyleSheet.create({
  backButton: {
    width: 44,
    height: 44,
    alignItems: 'center',
    justifyContent: 'center',
  },
  headerActions: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  compactButton: {
    minHeight: 48,
    paddingHorizontal: 12,
  },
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
