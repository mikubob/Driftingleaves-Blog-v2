import { router, useFocusEffect } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Pressable, StyleSheet, TextInput, useColorScheme, View } from 'react-native';

import {
  batchDeleteExperiences,
  batchUpdateExperienceStatus,
  createExperience,
  prepareExperienceBatchItems,
  readExperienceDetail,
  readExperiences,
  readExperienceSortOrder,
  saveExperienceSortOrder,
  updateExperience,
  type ExperienceItem,
  type ExperienceStatus,
  type ExperienceType,
} from '@/api/experience';
import { pickAdminFile, uploadDisplayImage } from '@/api/file';
import { AdminBadge } from '@/components/admin-badge';
import { AdminScreen } from '@/components/admin-screen';
import { BottomSheet } from '@/components/bottom-sheet';
import { DetailCard, DetailRow } from '@/components/detail-card';
import { ElasticSwitch } from '@/components/elastic-switch';
import { FilterDrawer, FilterOptionGroup } from '@/components/filter-drawer';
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
import { isSessionEnded, SessionError, sessionErrorText } from '@/lib/api-client';
import { canBrowseExperiences, hasAllScope, hasPermission, useSession } from '@/session/session';

type TypeTab = 'all' | '0' | '1' | '2';

const TYPE_META: Record<ExperienceType, { label: string; titleLabel: string; subtitleLabel: string }> = {
  0: { label: '教育经历', titleLabel: '学校名称', subtitleLabel: '专业 / 学历' },
  1: { label: '工作 / 实习', titleLabel: '公司名称', subtitleLabel: '职位 / 部门' },
  2: { label: '项目经历', titleLabel: '项目名称', subtitleLabel: '担任角色 / 技术栈' },
};

const DATE_PATTERN = /^\d{4}-\d{2}-\d{2}$/;

/** 解析排序值输入，空字符串默认为 0，超出 32 位有符号整数范围返回 null。 */
function parseSortOrder(raw: string): number | null {
  const trimmed = raw.trim();
  if (!trimmed) return 0;
  if (!/^-?\d+$/.test(trimmed)) return null;
  const num = Number(trimmed);
  if (!Number.isSafeInteger(num) || num < -2147483648 || num > 2147483647) return null;
  return num;
}

/** 计算字符串按 UTF-8 编码后的字节长度，用于校验 Markdown 内容上限。 */
function utf8ByteLength(text: string): number {
  return encodeURIComponent(text).replace(/%[0-9A-F]{2}/g, 'x').length;
}

/** 简历经历管理页面，支持按类型与状态筛选、新建编辑、批量变更状态、删除及手动排序。 */
export default function ExperiencesScreen() {
  const colors = useTheme();
  const isDark = useColorScheme() === 'dark';
  const { state, restore } = useSession();
  const account = state.phase === 'ready' && canBrowseExperiences(state.account) ? state.account : undefined;
  const generation = account?.generation;

  const canCreate = !!account && hasAllScope(account, 'cv:experience:create');
  const canUpdate = !!account && hasAllScope(account, 'cv:experience:update');
  const canDelete = !!account && hasAllScope(account, 'cv:experience:delete');
  const canUpload = !!account && hasPermission(account, 'blog:file:upload');

  const [search, setSearch] = useState('');
  const [keyword, setKeyword] = useState('');
  const [typeTab, setTypeTab] = useState<TypeTab>('all');
  const [statusFilter, setStatusFilter] = useState<ExperienceStatus | null>(null);
  const [filterOpen, setFilterOpen] = useState(false);
  const [draftStatus, setDraftStatus] = useState<ExperienceStatus | null>(null);

  const [rows, setRows] = useState<ExperienceItem[]>([]);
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
  const [detailData, setDetailData] = useState<{ experience: ExperienceItem; revision: string } | null>(null);

  const [editorMode, setEditorMode] = useState<'create' | 'edit' | null>(null);
  const [editId, setEditId] = useState<string | null>(null);
  const [editRevision, setEditRevision] = useState<string | null>(null);
  const [initialStatus, setInitialStatus] = useState<ExperienceStatus>(1);
  const [expTypeInput, setExpTypeInput] = useState<ExperienceType>(0);
  const [titleInput, setTitleInput] = useState('');
  const [subtitleInput, setSubtitleInput] = useState('');
  const [logoUrlInput, setLogoUrlInput] = useState('');
  const [contentInput, setContentInput] = useState('');
  const [startDateInput, setStartDateInput] = useState('');
  const [endDateInput, setEndDateInput] = useState('');
  const [sortInput, setSortInput] = useState('0');
  const [statusInput, setStatusInput] = useState<ExperienceStatus>(1);
  const [uploadingLogo, setUploadingLogo] = useState(false);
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

  /** 按当前筛选条件分页加载简历经历列表，并通过请求序号丢弃过期响应。 */
  const load = useCallback(
    async (nextPage: number, pullRefresh = false) => {
      // 1. 防止无会话或重复并发翻页，并记录本次请求序号。
      if (!generation || paging.current) return;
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

      // 2. 按类型、状态和关键词请求分页数据，仅写入最新一次请求的结果。
      try {
        const expType: ExperienceType | null = typeTab === 'all' ? null : (Number(typeTab) as ExperienceType);
        const result = await readExperiences(generation, {
          page: nextPage,
          pageSize: 20,
          keyword: keyword || undefined,
          status: statusFilter,
          experienceType: expType,
        });
        if (attempt !== requestNumber.current) return;
        setRows((current) => (nextPage === 1 ? result.records : [...current, ...result.records]));
        if (nextPage === 1) {
          const loadedIds = new Set(result.records.map((row) => row.experienceId));
          setSelectedIds((current) => current.length ? current.filter((id) => loadedIds.has(id)) : current);
        }
        setTotal(result.total);
        setPage(result.page);
        setTotalPages(Number(result.totalPages));
      } catch (failure) {
        if (attempt !== requestNumber.current) return;
        if (isSessionEnded(failure)) void restore();
        else setError({ message: sessionErrorText(failure, '简历经历加载失败'), page: nextPage, pullRefresh });
      } finally {
        // 3. 释放翻页锁并结束加载状态。
        if (attempt === requestNumber.current) {
          paging.current = false;
          setLoading(false);
          setRefreshing(false);
        }
      }
    },
    [generation, keyword, restore, statusFilter, typeTab],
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

  /** 重置分页数据与多选状态，并使在途列表请求失效。 */
  function resetPaging() {
    requestNumber.current += 1;
    paging.current = false;
    setRows([]);
    setPage(0);
    setTotalPages(0);
    setSelectedIds([]);
  }

  /** 提交搜索关键词，关键词变化时重置分页重新查询。 */
  function submitSearch() {
    const text = search.trim();
    if (text === keyword) return;
    resetPaging();
    setKeyword(text);
  }

  /** 切换经历类型分栏。 */
  function switchTab(next: TypeTab) {
    if (next === typeTab) return;
    resetPaging();
    setTypeTab(next);
  }

  /** 切换单条经历的选中状态。 */
  function toggleSelect(id: string) {
    setSelectedIds((prev) => (prev.includes(id) ? prev.filter((item) => item !== id) : [...prev, id]));
  }

  /** 打开经历详情抽屉并拉取最新详情与版本号。 */
  async function openDetail(experienceId: string) {
    if (!generation) return;
    const attempt = ++detailRequest.current;
    setDetailId(experienceId);
    setDetailLoading(true);
    setDetailError('');
    setDetailData(null);
    try {
      const result = await readExperienceDetail(generation, experienceId);
      if (attempt !== detailRequest.current) return;
      setDetailData(result);
    } catch (failure) {
      if (attempt !== detailRequest.current) return;
      if (isSessionEnded(failure)) {
        setDetailId(null);
        void restore();
      } else {
        setDetailError(sessionErrorText(failure, '经历详情加载失败'));
      }
    } finally {
      if (attempt === detailRequest.current) setDetailLoading(false);
    }
  }

  /** 打开新建表单并按当前分栏预置默认经历类型。 */
  function openCreate() {
    setEditorMode('create');
    setEditId(null);
    setEditRevision(null);
    setInitialStatus(1);
    setExpTypeInput(typeTab === 'all' ? 0 : (Number(typeTab) as ExperienceType));
    setTitleInput('');
    setSubtitleInput('');
    setLogoUrlInput('');
    setContentInput('');
    setStartDateInput('');
    setEndDateInput('');
    setSortInput('0');
    setStatusInput(1);
    setFormError('');
    setFormConflict(false);
  }

  /** 从详情数据进入编辑表单并回显当前字段与版本号。 */
  function openEditFromDetail(data: { experience: ExperienceItem; revision: string }) {
    setDetailId(null);
    setEditorMode('edit');
    setEditId(data.experience.experienceId);
    setEditRevision(data.revision);
    setInitialStatus(data.experience.status);
    setExpTypeInput(data.experience.experienceType);
    setTitleInput(data.experience.title);
    setSubtitleInput(data.experience.subtitle ?? '');
    setLogoUrlInput(data.experience.logoUrl ?? '');
    setContentInput(data.experience.content);
    setStartDateInput(data.experience.startDate);
    setEndDateInput(data.experience.endDate ?? '');
    setSortInput(String(data.experience.sortOrder));
    setStatusInput(data.experience.status);
    setFormError('');
    setFormConflict(false);
  }

  /** 发生版本冲突时重新读取服务端最新版本，可选保留本地输入或重置表单。 */
  async function reloadEditVersion(keepInputs: boolean) {
    if (!generation || !editId) return;
    try {
      // 1. 重新读取最新详情并同步版本号与初始状态。
      const latest = await readExperienceDetail(generation, editId);
      setEditRevision(latest.revision);
      setInitialStatus(latest.experience.status);

      // 2. 选择放弃修改时用服务端最新内容覆写表单字段。
      if (!keepInputs) {
        setExpTypeInput(latest.experience.experienceType);
        setTitleInput(latest.experience.title);
        setSubtitleInput(latest.experience.subtitle ?? '');
        setLogoUrlInput(latest.experience.logoUrl ?? '');
        setContentInput(latest.experience.content);
        setStartDateInput(latest.experience.startDate);
        setEndDateInput(latest.experience.endDate ?? '');
        setSortInput(String(latest.experience.sortOrder));
        setStatusInput(latest.experience.status);
      }

      // 3. 清除冲突标记并提示用户。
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

  /** 选择本地图片并上传为经历 Logo，成功后回填地址。 */
  async function pickAndUploadLogo() {
    if (!generation || uploadingLogo || saving) return;
    setFormError('');
    try {
      const picked = await pickAdminFile(generation, 'image');
      if (!picked) return;
      setUploadingLogo(true);
      const uploadedUrl = await trackUpload(picked.name, (onProgress) =>
        uploadDisplayImage(generation, picked.uri, 'EXPERIENCE_LOGO', onProgress),
      );
      setLogoUrlInput(uploadedUrl);
      setNotice({ text: 'Logo 已上传，保存后生效', tone: 'success' });
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setFormError(sessionErrorText(failure, 'Logo 上传失败'));
    } finally {
      setUploadingLogo(false);
    }
  }

  /** 校验并提交新建或编辑简历经历；编辑时若状态变化会使用最新版本号同步状态。 */
  async function submitEditor() {
    if (!generation || !editorMode || saving || uploadingLogo) return;

    // 1. 校验标题、Markdown 字节上限、起止日期及排序值。
    const title = titleInput.trim();
    const content = contentInput;
    const startDate = startDateInput.trim();
    const endDate = endDateInput.trim();
    const sortOrder = parseSortOrder(sortInput);

    if (!title || title.length > 200) {
      setFormError(`${TYPE_META[expTypeInput].titleLabel}不能为空，且不超过 200 字`);
      return;
    }
    if (!content.trim() || utf8ByteLength(content) > 65535) {
      setFormError('经历内容不能为空，且 UTF-8 不超过 65,535 字节');
      return;
    }
    if (!DATE_PATTERN.test(startDate)) {
      setFormError('开始日期格式须为 YYYY-MM-DD');
      return;
    }
    if (endDate && !DATE_PATTERN.test(endDate)) {
      setFormError('结束日期格式须为 YYYY-MM-DD，留空表示至今');
      return;
    }
    if (endDate && endDate < startDate) {
      setFormError('结束日期不能早于开始日期');
      return;
    }
    if (sortOrder === null) {
      setFormError('排序须为有效整数');
      return;
    }

    // 2. 按新建或编辑模式提交资料；编辑时如状态发生变化则追加状态更新请求。
    setFormError('');
    setSaving(true);
    try {
      if (editorMode === 'create') {
        await createExperience(generation, {
          experienceType: expTypeInput,
          title,
          subtitle: subtitleInput.trim() || null,
          logoUrl: logoUrlInput.trim() || null,
          content,
          startDate,
          endDate: endDate || null,
          sortOrder,
          status: statusInput,
        });
        setEditorMode(null);
        setNotice({ text: '简历经历已创建', tone: 'success' });
        resetPaging();
        void load(1);
      } else if (editId && editRevision) {
        const saved = await updateExperience(generation, editId, editRevision, {
          experienceType: expTypeInput,
          title,
          subtitle: subtitleInput.trim() || null,
          logoUrl: logoUrlInput.trim() || null,
          content,
          startDate,
          endDate: endDate || null,
          sortOrder,
        });
        setEditRevision(saved.revision);
        if (statusInput !== initialStatus) {
          await batchUpdateExperienceStatus(generation, [{ id: editId, revision: saved.revision }], statusInput);
          setInitialStatus(statusInput);
        }
        setEditorMode(null);
        setNotice({ text: '简历经历已保存', tone: 'success' });
        resetPaging();
        void load(1);
      }
    } catch (failure) {
      // 3. 区分会话失效、版本冲突与其他提交错误。
      if (isSessionEnded(failure)) {
        setEditorMode(null);
        void restore();
      } else if (failure instanceof SessionError && (failure.status === 412 || failure.code === 'REVISION_CONFLICT')) {
        setFormConflict(true);
        setFormError('该经历已被其他端修改，请读取最新版本后重新保存。');
      } else {
        setFormError(sessionErrorText(failure, '保存简历经历失败'));
      }
    } finally {
      setSaving(false);
    }
  }

  /** 批量更新经历展示状态，提交前先拉取各条记录最新版本号。 */
  async function runBatchStatus(ids: string[], nextStatus: ExperienceStatus) {
    if (!generation || batchBusy || ids.length === 0) return;
    setBatchBusy(true);
    try {
      // 1. 拉取目标记录的版本号并提交批量状态更新。
      const items = await prepareExperienceBatchItems(generation, ids);
      await batchUpdateExperienceStatus(generation, items, nextStatus);

      // 2. 清理选择态与抽屉，刷新列表。
      setSelectedIds([]);
      setSelecting(false);
      setDetailId(null);
      setNotice({ text: `已将 ${ids.length} 条经历设为${nextStatus === 1 ? '展示中' : '已隐藏'}`, tone: 'success' });
      resetPaging();
      void load(1);
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setNotice({ text: sessionErrorText(failure, '状态变更失败'), tone: 'error' });
    } finally {
      setBatchBusy(false);
    }
  }

  /** 批量删除选中的简历经历，提交前先获取各条记录最新版本号。 */
  async function executeDelete(ids: string[]) {
    if (!generation || batchBusy || ids.length === 0) return;
    setBatchBusy(true);
    try {
      // 1. 准备批量删除所需的版本凭证并执行删除。
      const items = await prepareExperienceBatchItems(generation, ids);
      await batchDeleteExperiences(generation, items);

      // 2. 关闭确认弹窗与详情抽屉，重置列表。
      setConfirmDeleteIds(null);
      setSelectedIds([]);
      setSelecting(false);
      setDetailId(null);
      setNotice({ text: `已删除 ${ids.length} 条简历经历`, tone: 'success' });
      resetPaging();
      void load(1);
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setNotice({ text: sessionErrorText(failure, '删除简历经历失败'), tone: 'error' });
    } finally {
      setBatchBusy(false);
    }
  }

  if (!account) return null;

  const activeMeta = TYPE_META[expTypeInput];
  const allVisibleSelected = rows.length > 0 && rows.every((row) => selectedIds.includes(row.experienceId));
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
        title="简历经历"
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
            <ToolbarButton
              icon="filter"
              label="筛选条件"
              active={statusFilter !== null}
              onPress={() => {
                setDraftStatus(statusFilter);
                setFilterOpen(true);
              }}
            />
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
                accessibilityLabel="新建简历经历"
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
              setSelectedIds(allVisibleSelected ? [] : rows.map((row) => row.experienceId))
            }
            onExit={() => {
              setSelecting(false);
              setSelectedIds([]);
            }}
          />
        ) : null}

      <SegmentedControl<TypeTab>
        value={typeTab}
        onChange={switchTab}
        options={[
          { value: 'all', label: '全部' },
          { value: '0', label: '教育' },
          { value: '1', label: '工作' },
          { value: '2', label: '项目' },
        ]}
      />

      <View style={[styles.searchRow, { backgroundColor: colors.surface, borderColor: colors.hairline }]}>
        <TextInput
          value={search}
          onChangeText={setSearch}
          onSubmitEditing={submitSearch}
          returnKeyType="search"
          placeholder="搜索学校 / 公司 / 项目名称"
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
        <ResourceEmptyCard icon={{ ios: 'briefcase', android: 'work' }} title="暂无简历经历" />
      ) : null}

      {rows.length > 0 ? (
        <View style={styles.list}>
          {rows.map((item) => {
            const selected = selectedIds.includes(item.experienceId);
            const meta = TYPE_META[item.experienceType];
            return (
              <PressableScale
                key={item.experienceId}
                accessibilityRole="button"
                onPress={() => (activeSelecting ? toggleSelect(item.experienceId) : void openDetail(item.experienceId))}
                onLongPress={() => {
                  if (!canAnyBatch) return;
                  setSelecting(true);
                  toggleSelect(item.experienceId);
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
                      {item.title}
                    </ThemedText>
                    <ThemedText type="small" themeColor="textSecondary" numberOfLines={1}>
                      {item.subtitle || '—'}
                    </ThemedText>
                  </View>
                  <AdminBadge
                    label={item.status === 1 ? '展示中' : '已隐藏'}
                    tone={item.status === 1 ? 'success' : 'neutral'}
                    pill
                  />
                </View>
                <View style={styles.cardFooter}>
                  <View style={styles.metaBadges}>
                    <AdminBadge label={meta.label} tone="neutral" pill />
                    <ThemedText type="small" themeColor="textMuted">
                      {item.startDate} ~ {item.endDate || '至今'}
                    </ThemedText>
                  </View>
                  <ThemedText type="small" themeColor="textMuted">
                    排序 {item.sortOrder}
                  </ThemedText>
                </View>
              </PressableScale>
            );
          })}
        </View>
      ) : null}

      {page < totalPages && !loading ? (
        <ActionButton label="加载更多" variant="secondary" onPress={() => void load(page + 1)} />
      ) : null}

      {filterOpen ? (
        <FilterDrawer
          title="筛选简历经历"
          close={() => setFilterOpen(false)}
          onReset={() => {
            setFilterOpen(false);
            if (statusFilter !== null) {
              resetPaging();
              setStatusFilter(null);
            }
          }}
          onApply={() => {
            setFilterOpen(false);
            if (draftStatus !== statusFilter) {
              resetPaging();
              setStatusFilter(draftStatus);
            }
          }}>
          <FilterOptionGroup<ExperienceStatus | null>
            label="展示状态"
            value={draftStatus}
            onChange={setDraftStatus}
            options={[
              { value: null, label: '全部状态' },
              { value: 1, label: '展示中' },
              { value: 0, label: '已隐藏' },
            ]}
          />
        </FilterDrawer>
      ) : null}

      {detailId ? (
        <BottomSheet title="简历经历详情" close={() => setDetailId(null)}>
          {detailLoading ? (
            <View style={styles.centerBox}>
              <ActivityIndicator color={colors.text} />
            </View>
          ) : detailError ? (
            <ResourceErrorCard message={detailError} onRetry={() => void openDetail(detailId)} />
          ) : detailData ? (
            <View style={styles.detailBody}>
              <DetailCard>
                <DetailRow label="经历类型" value={TYPE_META[detailData.experience.experienceType].label} />
                <DetailRow label={TYPE_META[detailData.experience.experienceType].titleLabel} value={detailData.experience.title} />
                <DetailRow label={TYPE_META[detailData.experience.experienceType].subtitleLabel} value={detailData.experience.subtitle || '—'} />
                <DetailRow label="起止时间" value={`${detailData.experience.startDate} ～ ${detailData.experience.endDate || '至今'}`} />
                <DetailRow label="Logo 地址" value={detailData.experience.logoUrl || '—'} />
                <DetailRow label="经历内容（Markdown）" value={detailData.experience.content} />
                <DetailRow label="排序权重" value={detailData.experience.sortOrder} mono />
                <DetailRow label="展示状态">
                  <AdminBadge
                    label={detailData.experience.status === 1 ? '展示中' : '已隐藏'}
                    tone={detailData.experience.status === 1 ? 'success' : 'neutral'}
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
                    label={detailData.experience.status === 1 ? '设为隐藏' : '设为展示'}
                    variant={detailData.experience.status === 1 ? 'warning' : 'success'}
                    onPress={() =>
                      void runBatchStatus(
                        [detailData.experience.experienceId],
                        detailData.experience.status === 1 ? 0 : 1,
                      )
                    }
                    disabled={batchBusy}
                  />
                ) : null}
                {canDelete ? (
                  <ActionButton
                    label="删除简历经历"
                    variant="danger"
                    onPress={() => setConfirmDeleteIds([detailData.experience.experienceId])}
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
          title={editorMode === 'create' ? '新建简历经历' : '编辑简历经历'}
          dismissDisabled={saving || uploadingLogo}
          close={() => setEditorMode(null)}>
          <View style={styles.form}>
            <View style={styles.field}>
              <ThemedText type="small" themeColor="textSecondary">
                经历类型
              </ThemedText>
              <SegmentedControl<'0' | '1' | '2'>
                value={String(expTypeInput) as '0' | '1' | '2'}
                onChange={(val) => setExpTypeInput(Number(val) as ExperienceType)}
                options={[
                  { value: '0', label: '教育经历' },
                  { value: '1', label: '工作/实习' },
                  { value: '2', label: '项目经历' },
                ]}
              />
            </View>
            <View style={styles.field}>
              <ThemedText type="small" themeColor="textSecondary">
                {activeMeta.titleLabel} *
              </ThemedText>
              <TextInput
                value={titleInput}
                onChangeText={setTitleInput}
                editable={!saving}
                maxLength={200}
                placeholder={`请输入${activeMeta.titleLabel}`}
                placeholderTextColor={colors.textMuted}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            <View style={styles.field}>
              <ThemedText type="small" themeColor="textSecondary">
                {activeMeta.subtitleLabel}
              </ThemedText>
              <TextInput
                value={subtitleInput}
                onChangeText={setSubtitleInput}
                editable={!saving}
                maxLength={200}
                placeholder={`选填${activeMeta.subtitleLabel}`}
                placeholderTextColor={colors.textMuted}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            <View style={styles.field}>
              <View style={styles.labelActionRow}>
                <ThemedText type="small" themeColor="textSecondary">
                  Logo 地址
                </ThemedText>
                {canUpload ? (
                  <Pressable onPress={() => void pickAndUploadLogo()} disabled={uploadingLogo || saving}>
                    <ThemedText type="small" style={{ color: colors.text }}>
                      {uploadingLogo ? '上传中…' : '上传 Logo'}
                    </ThemedText>
                  </Pressable>
                ) : null}
              </View>
              <FileUploadProgress progress={progress} />
              <TextInput
                value={logoUrlInput}
                onChangeText={setLogoUrlInput}
                editable={!saving && !uploadingLogo}
                maxLength={2048}
                autoCapitalize="none"
                placeholder="上传展示图后自动回填"
                placeholderTextColor={colors.textMuted}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            <View style={styles.dateRow}>
              <View style={[styles.field, styles.halfField]}>
                <ThemedText type="small" themeColor="textSecondary">
                  开始日期 *
                </ThemedText>
                <TextInput
                  value={startDateInput}
                  onChangeText={setStartDateInput}
                  editable={!saving}
                  maxLength={10}
                  placeholder="2023-09-01"
                  placeholderTextColor={colors.textMuted}
                  style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
                />
              </View>
              <View style={[styles.field, styles.halfField]}>
                <ThemedText type="small" themeColor="textSecondary">
                  结束日期（留空至今）
                </ThemedText>
                <TextInput
                  value={endDateInput}
                  onChangeText={setEndDateInput}
                  editable={!saving}
                  maxLength={10}
                  placeholder="2025-06-30"
                  placeholderTextColor={colors.textMuted}
                  style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
                />
              </View>
            </View>
            <View style={styles.field}>
              <ThemedText type="small" themeColor="textSecondary">
                Markdown 内容 *
              </ThemedText>
              <TextInput
                value={contentInput}
                onChangeText={setContentInput}
                editable={!saving}
                multiline
                placeholder="支持 Markdown 格式描述经历要点"
                placeholderTextColor={colors.textMuted}
                style={[
                  styles.input,
                  styles.multiline,
                  { color: colors.text, borderColor: colors.border, backgroundColor: colors.background },
                ]}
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
              <ThemedText type="smallBold">展示经历</ThemedText>
              <ElasticSwitch
                value={statusInput === 1}
                onValueChange={(next) => setStatusInput(next ? 1 : 0)}
                disabled={saving}
                accessibilityLabel="展示经历"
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
              label={saving ? '保存中…' : '保存简历经历'}
              onPress={() => void submitEditor()}
              disabled={saving || uploadingLogo}
            />
          </View>
        </BottomSheet>
      ) : null}

      {confirmDeleteIds ? (
        <BottomSheet
          title="确认删除简历经历"
          compact
          dismissDisabled={batchBusy}
          close={() => setConfirmDeleteIds(null)}>
          <View style={styles.confirmBox}>
            <ThemedText type="small" themeColor="textSecondary">
              确认删除已选中的 {confirmDeleteIds.length} 条简历经历？删除后不可恢复。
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
          title="调整简历经历顺序"
          generation={generation}
          loadOrder={readExperienceSortOrder}
          saveOrder={saveExperienceSortOrder}
          onSessionEnded={() => {
            setOrderOpen(false);
            void restore();
          }}
          close={() => setOrderOpen(false)}
          onSaved={() => {
            setOrderOpen(false);
            setNotice({ text: '简历经历顺序已保存', tone: 'success' });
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
  metaBadges: { flexDirection: 'row', alignItems: 'center', gap: 8, flex: 1 },
  centerBox: { paddingVertical: 28, alignItems: 'center' },
  detailBody: { gap: 12, paddingBottom: 16 },
  detailActions: { gap: 8, marginTop: 8 },
  form: { gap: 14, paddingBottom: 16 },
  field: { gap: 6 },
  dateRow: { flexDirection: 'row', gap: 10 },
  halfField: { flex: 1 },
  labelActionRow: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  input: { borderWidth: 1, borderRadius: Radii.control, paddingHorizontal: 12, paddingVertical: 10, fontSize: 15 },
  multiline: { minHeight: 112, textAlignVertical: 'top' },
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
