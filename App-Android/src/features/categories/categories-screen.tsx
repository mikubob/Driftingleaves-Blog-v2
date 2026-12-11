import { ActionRow } from '@/components/action-row';
import { router, useFocusEffect } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useRef, useState } from 'react';
import {
  ActivityIndicator,
  Pressable,
  RefreshControl,
  ScrollView,
  StyleSheet,
  TextInput,
  View,
} from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import {
  batchDeleteCategories,
  batchUpdateCategoryStatus,
  createCategory,
  prepareCategoryBatchItems,
  readCategories,
  readCategoryDetail,
  readCategorySortOrder,
  saveCategorySortOrder,
  updateCategory,
  type CategoryItem,
  type CategoryStatus,
} from '@/api/category';
import { AdminBadge } from '@/components/admin-badge';
import { BottomSheet } from '@/components/bottom-sheet';
import { DetailCard, DetailRow } from '@/components/detail-card';
import { ElasticSwitch } from '@/components/elastic-switch';
import { FilterDrawer, FilterOptionGroup, type FilterOption } from '@/components/filter-drawer';
import { ManualOrderSheet } from '@/components/manual-order-sheet';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import {
  ResourceEmptyCard,
  ResourceErrorCard,
  ResourceListSkeleton,
  type ResourcePageError,
} from '@/components/resource-state-view';
import { SelectionBar, SelectionCheckbox, selectionCardStyle, type SelectionAction } from '@/components/selection-bar';
import { ThemedText } from '@/components/themed-text';
import { ToolbarButton } from '@/components/toolbar-button';
import { ToastPill, type ToastTone } from '@/components/toast-pill';
import { DASHBOARD_HREF } from '@/constants/routes';
import { cardShadow, Fonts, MaxContentWidth, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { isSessionEnded, SessionError, sessionErrorText } from '@/lib/api-client';
import { canBrowseCategories, hasPermission, useSession } from '@/session/session';

const STATUS_OPTIONS: readonly FilterOption<CategoryStatus | null>[] = [
  { label: '全部分类', value: null },
  { label: '展示中', value: 1 },
  { label: '已隐藏', value: 0 },
];

const SLUG_PATTERN = /^[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*$/;

type FormState = {
  id: string | null;
  revision: string;
  initialStatus: CategoryStatus;
  categoryName: string;
  slug: string;
  description: string;
  sortOrder: string;
  status: CategoryStatus;
};

type ConfirmDialog =
  | { kind: 'status'; ids: string[]; status: CategoryStatus; label: string }
  | { kind: 'delete'; ids: string[]; label: string };

/** 生成新建分类表单的默认初始状态。 */
function emptyForm(): FormState {
  return {
    id: null,
    revision: '',
    initialStatus: 1,
    categoryName: '',
    slug: '',
    description: '',
    sortOrder: '0',
    status: 1,
  };
}

/** 将 ISO 时间字符串格式化为本机时区 24 小时制文本。 */
function formatUtcTime(raw?: string) {
  if (!raw) return '—';
  const parsed = new Date(raw);
  if (Number.isNaN(parsed.getTime())) return raw;
  return parsed.toLocaleString('zh-CN', { hour12: false });
}

/** 分类管理外层壳：切换账号或写权限变化时通过 key 重置页面状态并中止旧请求。 */
export default function CategoriesScreen() {
  const { state } = useSession();
  const account = state.phase === 'ready' && canBrowseCategories(state.account) ? state.account : undefined;
  if (!account) return null;
  const canBatch =
    hasPermission(account, 'blog:category:update') || hasPermission(account, 'blog:category:delete');
  return <CategoriesContent key={`${account.generation}:${canBatch ? 1 : 0}`} />;
}

/** 分类管理全流程页面：查询、筛选抽屉、多选批处理、详情、新建、编辑（含 412 冲突恢复）、删除与手动排序。 */
function CategoriesContent() {
  const colors = useTheme();
  const isDark = colors.isDark;
  const { state, restore } = useSession();
  const account = state.phase === 'ready' && canBrowseCategories(state.account) ? state.account : undefined;
  const generation = account?.generation;
  const canCreate = account ? hasPermission(account, 'blog:category:create') : false;
  const canUpdate = account ? hasPermission(account, 'blog:category:update') : false;
  const canDelete = account ? hasPermission(account, 'blog:category:delete') : false;
  const canBatch = canUpdate || canDelete;

  // 列表与筛选状态
  const [search, setSearch] = useState('');
  const [searchFocused, setSearchFocused] = useState(false);
  const [keyword, setKeyword] = useState('');
  const [statusFilter, setStatusFilter] = useState<CategoryStatus | null>(null);
  const [filterOpen, setFilterOpen] = useState(false);
  const [draftStatus, setDraftStatus] = useState<CategoryStatus | null>(null);
  const [rows, setRows] = useState<CategoryItem[]>([]);
  const [page, setPage] = useState(0);
  const [total, setTotal] = useState('0');
  const [totalPages, setTotalPages] = useState(0);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<ResourcePageError>();

  // 多选与批量状态
  const [selecting, setSelecting] = useState(false);
  const [selectedIds, setSelectedIds] = useState<Set<string>>(() => new Set());
  const [busyAction, setBusyAction] = useState(false);
  const [confirmDialog, setConfirmDialog] = useState<ConfirmDialog | null>(null);

  // 详情抽屉状态
  const [detailTargetId, setDetailTargetId] = useState<string | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detailError, setDetailError] = useState('');
  const [detailData, setDetailData] = useState<{ category: CategoryItem; revision: string } | null>(null);

  // 新建/编辑抽屉状态
  const [formOpen, setFormOpen] = useState(false);
  const [form, setForm] = useState<FormState>(emptyForm);
  const [formError, setFormError] = useState('');
  const [formSaving, setFormSaving] = useState(false);
  const [editConflict, setEditConflict] = useState(false);
  const [conflictServerData, setConflictServerData] = useState<CategoryItem | null>(null);
  const [reloadingConflict, setReloadingConflict] = useState(false);

  // 排序抽屉状态
  const [sortOpen, setSortOpen] = useState(false);

  // 顶部浮动提示
  const [toast, setToast] = useState<{ message: string; tone: ToastTone } | null>(null);
  const toastTimer = useRef<ReturnType<typeof setTimeout> | null>(null);

  // 请求代次与中止标记
  const listRequestId = useRef(0);
  const detailRequestId = useRef(0);
  const actionRequestId = useRef(0);
  const paging = useRef(false);

  /** 展示顶部浮动提示并在超时后自动收起。 */
  const showToast = useCallback((message: string, tone: ToastTone = 'success') => {
    if (toastTimer.current) clearTimeout(toastTimer.current);
    setToast({ message, tone });
    toastTimer.current = setTimeout(() => setToast(null), 2600);
  }, []);

  useEffect(() => {
    return () => {
      if (toastTimer.current) clearTimeout(toastTimer.current);
      listRequestId.current += 1;
      detailRequestId.current += 1;
      actionRequestId.current += 1;
      paging.current = false;
    };
  }, []);

  /** 分页加载分类列表，刷新首页时同步裁剪已不存在的选中项。 */
  const loadList = useCallback(
    async (nextPage: number, pullRefresh = false) => {
      if (!generation || paging.current) return;
      paging.current = true;
      const attempt = ++listRequestId.current;
      setLoading(true);
      if (pullRefresh) setRefreshing(true);
      setError(undefined);
      if (nextPage === 1 && !pullRefresh) {
        setPage(0);
        setTotalPages(0);
        setRows([]);
      }
      try {
        const result = await readCategories(generation, {
          page: nextPage,
          pageSize: 20,
          keyword,
          status: statusFilter,
        });
        if (attempt !== listRequestId.current) return;
        setRows((current) => (nextPage === 1 ? result.records : [...current, ...result.records]));
        setPage(result.page);
        setTotal(result.total);
        setTotalPages(Number(result.totalPages));
        if (nextPage === 1) {
          // 刷新首页后只保留当前已加载列表中仍存在的选中项。
          const loadedIds = new Set(result.records.map((item) => item.categoryId));
          setSelectedIds((current) => {
            if (current.size === 0) return current;
            const next = new Set<string>();
            current.forEach((id) => {
              if (loadedIds.has(id)) next.add(id);
            });
            return next;
          });
        }
      } catch (failure) {
        if (attempt !== listRequestId.current) return;
        if (isSessionEnded(failure)) {
          void restore();
        } else {
          setError({ message: sessionErrorText(failure, '分类加载失败'), page: nextPage, pullRefresh });
        }
      } finally {
        if (attempt === listRequestId.current) {
          paging.current = false;
          setLoading(false);
          setRefreshing(false);
        }
      }
    },
    [generation, keyword, restore, statusFilter],
  );

  useFocusEffect(
    useCallback(() => {
      void loadList(1);
      return () => {
        // 离开页面时中止旧请求并清理选区。
        listRequestId.current += 1;
        detailRequestId.current += 1;
        actionRequestId.current += 1;
        paging.current = false;
        setSelecting(false);
        setSelectedIds(new Set());
      };
    }, [loadList]),
  );

  /** 重置列表分页与多选状态，并作废在途列表请求。 */
  function resetListAndSelection() {
    listRequestId.current += 1;
    paging.current = false;
    setSelecting(false);
    setSelectedIds(new Set());
    setRows([]);
    setPage(0);
    setTotalPages(0);
    setError(undefined);
    setLoading(true);
  }

  /** 提交搜索关键词，关键词变化时重置并重新查询。 */
  function submitSearch() {
    const trimmed = search.trim();
    if (trimmed === keyword) return;
    resetListAndSelection();
    setKeyword(trimmed);
  }

  /** 清空搜索框并在存在有效关键词时刷新列表。 */
  function clearSearch() {
    setSearch('');
    if (!keyword) return;
    resetListAndSelection();
    setKeyword('');
  }

  /** 打开筛选抽屉并同步当前展示状态筛选条件。 */
  function openFilterDrawer() {
    setDraftStatus(statusFilter);
    setFilterOpen(true);
  }

  /** 应用抽屉中的展示状态筛选条件。 */
  function applyFilterDrawer() {
    setFilterOpen(false);
    if (draftStatus === statusFilter) return;
    resetListAndSelection();
    setStatusFilter(draftStatus);
  }

  /** 重置搜索关键词与状态筛选条件并刷新列表。 */
  function resetAllFilters() {
    setFilterOpen(false);
    setDraftStatus(null);
    setSearch('');
    const changed = keyword !== '' || statusFilter !== null;
    if (changed) {
      resetListAndSelection();
      setKeyword('');
      setStatusFilter(null);
    } else {
      void loadList(1);
    }
  }

  /** 切换单个分类的选中状态。 */
  function toggleRowSelection(categoryId: string) {
    setSelectedIds((current) => {
      const next = new Set(current);
      if (next.has(categoryId)) next.delete(categoryId);
      else next.add(categoryId);
      return next;
    });
  }

  /** 全选或取消全选当前已加载的分类。 */
  function toggleSelectAll() {
    if (rows.length === 0) return;
    const allSelected = rows.every((row) => selectedIds.has(row.categoryId));
    if (allSelected) {
      setSelectedIds(new Set());
    } else {
      setSelectedIds(new Set(rows.map((row) => row.categoryId)));
    }
  }

  /** 退出多选模式并清空已选集合。 */
  function exitSelection() {
    setSelecting(false);
    setSelectedIds(new Set());
  }

  /** 拉取单个分类详情并在底部抽屉展示。 */
  const loadDetail = useCallback(
    async (categoryId: string) => {
      if (!generation) return;
      const attempt = ++detailRequestId.current;
      setDetailTargetId(categoryId);
      setDetailLoading(true);
      setDetailError('');
      setDetailData(null);
      try {
        const result = await readCategoryDetail(generation, categoryId);
        if (attempt !== detailRequestId.current) return;
        setDetailData(result);
      } catch (failure) {
        if (attempt !== detailRequestId.current) return;
        if (isSessionEnded(failure)) {
          setDetailTargetId(null);
          void restore();
        } else {
          setDetailError(sessionErrorText(failure, '分类详情加载失败'));
        }
      } finally {
        if (attempt === detailRequestId.current) {
          setDetailLoading(false);
        }
      }
    },
    [generation, restore],
  );

  /** 关闭分类详情抽屉并作废在途详情请求。 */
  function closeDetail() {
    detailRequestId.current += 1;
    setDetailTargetId(null);
    setDetailData(null);
    setDetailError('');
  }

  /** 打开新建分类表单并重置冲突与错误状态。 */
  function openCreateForm() {
    setForm(emptyForm());
    setFormError('');
    setEditConflict(false);
    setConflictServerData(null);
    setFormOpen(true);
  }

  /** 打开编辑分类表单并回填当前分类数据与版本号。 */
  function openEditForm(category: CategoryItem, revision: string) {
    closeDetail();
    setForm({
      id: category.categoryId,
      revision,
      initialStatus: category.status,
      categoryName: category.categoryName,
      slug: category.slug,
      description: category.description ?? '',
      sortOrder: String(category.sortOrder),
      status: category.status,
    });
    setFormError('');
    setEditConflict(false);
    setConflictServerData(null);
    setFormOpen(true);
  }

  /** 412 版本冲突后重新拉取服务器最新分类，可选保留本地输入或覆盖为服务端内容。 */
  async function reloadConflictDetail(applyServerValues: boolean) {
    if (!generation || !form.id || reloadingConflict) return;
    const attempt = ++actionRequestId.current;
    setReloadingConflict(true);
    setFormError('');
    try {
      const latest = await readCategoryDetail(generation, form.id);
      if (attempt !== actionRequestId.current) return;
      setEditConflict(false);
      setConflictServerData(applyServerValues ? null : latest.category);
      if (applyServerValues) {
        setForm({
          id: latest.category.categoryId,
          revision: latest.revision,
          initialStatus: latest.category.status,
          categoryName: latest.category.categoryName,
          slug: latest.category.slug,
          description: latest.category.description ?? '',
          sortOrder: String(latest.category.sortOrder),
          status: latest.category.status,
        });
        showToast('已载入服务器最新内容', 'neutral');
      } else {
        setForm((current) => ({
          ...current,
          revision: latest.revision,
          initialStatus: latest.category.status,
        }));
        showToast('已更新版本，请确认后重新保存', 'warning');
      }
    } catch (failure) {
      if (attempt !== actionRequestId.current) return;
      if (isSessionEnded(failure)) {
        setFormOpen(false);
        void restore();
      } else {
        setFormError(sessionErrorText(failure, '重新读取分类失败'));
      }
    } finally {
      if (attempt === actionRequestId.current) {
        setReloadingConflict(false);
      }
    }
  }

  /** 校验并保存新建或编辑分类；编辑时若状态发生变化，追加调用状态接口。 */
  async function handleSaveForm() {
    if (!generation || formSaving) return;
    // 1. 校验分类名称、Slug、描述长度与排序权重。
    const name = form.categoryName.trim();
    const slug = form.slug.trim();
    const desc = form.description.trim();
    const orderNum = Number(form.sortOrder.trim() || '0');

    if (!name || name.length > 64) {
      setFormError('请输入 1～64 字的分类名称');
      return;
    }
    if (!slug || slug.length > 100 || !SLUG_PATTERN.test(slug)) {
      setFormError('URL 标识仅支持字母、数字及单个连字符，例如 technology');
      return;
    }
    if (desc.length > 255) {
      setFormError('描述不能超过 255 字');
      return;
    }
    if (!Number.isInteger(orderNum) || orderNum < -2147483648 || orderNum > 2147483647) {
      setFormError('排序权重须为整数');
      return;
    }

    const attempt = ++actionRequestId.current;
    setFormSaving(true);
    setFormError('');
    setEditConflict(false);
    try {
      // 2. 新建模式直接创建；编辑模式先带版本提交资料更新。
      if (!form.id) {
        await createCategory(generation, {
          categoryName: name,
          slug,
          description: desc || null,
          sortOrder: orderNum,
          status: form.status,
        });
        if (attempt !== actionRequestId.current) return;
        setFormOpen(false);
        showToast('分类已创建');
        void loadList(1);
        return;
      }

      const saved = await updateCategory(generation, form.id, form.revision, {
        categoryName: name,
        slug,
        description: desc || null,
        sortOrder: orderNum,
      });
      if (attempt !== actionRequestId.current) return;
      setForm((current) => ({ ...current, revision: saved.revision }));

      // 3. 若编辑过程中展示状态发生变化，使用更新响应中的最新版本号同步提交状态变更。
      if (form.status !== form.initialStatus) {
        await batchUpdateCategoryStatus(
          generation,
          [{ id: form.id, revision: saved.revision }],
          form.status,
        );
        if (attempt !== actionRequestId.current) return;
        setForm((current) => ({ ...current, initialStatus: form.status }));
      }

      setFormOpen(false);
      setConflictServerData(null);
      showToast('分类已保存');
      void loadList(1);
    } catch (failure) {
      if (attempt !== actionRequestId.current) return;
      if (isSessionEnded(failure)) {
        setFormOpen(false);
        void restore();
        return;
      }
      if (failure instanceof SessionError && (failure.status === 412 || failure.code === 'REVISION_CONFLICT')) {
        setEditConflict(true);
        setFormError('该分类已被其他人修改，请先重新读取最新内容再保存');
      } else {
        setFormError(sessionErrorText(failure, '保存分类失败'));
      }
    } finally {
      if (attempt === actionRequestId.current) {
        setFormSaving(false);
      }
    }
  }

  /** 执行已确认的批量状态变更或删除操作，单条详情操作直接复用已有版本号。 */
  async function executeConfirmedAction() {
    if (!generation || !confirmDialog || busyAction) return;
    const dialog = confirmDialog;
    const attempt = ++actionRequestId.current;
    setBusyAction(true);
    try {
      // 1. 优先复用详情抽屉版本号，否则批量拉取目标最新版本号。
      let targets: { id: string; revision: string }[];
      if (
        dialog.ids.length === 1 &&
        detailData &&
        detailData.category.categoryId === dialog.ids[0]
      ) {
        targets = [{ id: dialog.ids[0], revision: detailData.revision }];
      } else {
        targets = await prepareCategoryBatchItems(
          generation,
          dialog.ids,
          () => attempt !== actionRequestId.current,
        );
      }
      if (attempt !== actionRequestId.current) return;

      // 2. 按操作类型提交状态变更或删除请求，成功后关闭抽屉并刷新列表。
      if (dialog.kind === 'status') {
        await batchUpdateCategoryStatus(generation, targets, dialog.status);
        if (attempt !== actionRequestId.current) return;
        showToast(dialog.status === 1 ? '已设为展示' : '已设为隐藏');
      } else {
        await batchDeleteCategories(generation, targets);
        if (attempt !== actionRequestId.current) return;
        showToast('分类已删除');
      }
      setConfirmDialog(null);
      closeDetail();
      exitSelection();
      void loadList(1);
    } catch (failure) {
      if (attempt !== actionRequestId.current) return;
      if (failure instanceof SessionError && failure.code === 'ABORTED') return;
      if (isSessionEnded(failure)) {
        setConfirmDialog(null);
        void restore();
      } else {
        setConfirmDialog(null);
        showToast(sessionErrorText(failure, '操作失败，请刷新后重试'), 'error');
      }
    } finally {
      if (attempt === actionRequestId.current) {
        setBusyAction(false);
      }
    }
  }

  if (!account) return null;

  const hasActiveFilter = statusFilter !== null || keyword.length > 0;
  const allVisibleSelected = rows.length > 0 && rows.every((row) => selectedIds.has(row.categoryId));

  let confirmationVariant: 'danger' | 'success' | 'warning' = 'danger';
  if (confirmDialog?.kind === 'status') {
    confirmationVariant = confirmDialog.status === 1 ? 'success' : 'warning';
  }

  const batchActions: SelectionAction[] = [];
  if (canUpdate) {
    batchActions.push(
      {
        key: 'show',
        label: '展示',
        variant: 'success',
        onPress: () =>
          setConfirmDialog({
            kind: 'status',
            ids: Array.from(selectedIds),
            status: 1,
            label: `确认将已选 ${selectedIds.size} 个分类设为展示？`,
          }),
      },
      {
        key: 'hide',
        label: '隐藏',
        variant: 'warning',
        onPress: () =>
          setConfirmDialog({
            kind: 'status',
            ids: Array.from(selectedIds),
            status: 0,
            label: `确认将已选 ${selectedIds.size} 个分类设为隐藏？`,
          }),
      },
    );
  }
  if (canDelete) {
    batchActions.push({
      key: 'delete',
      label: '删除',
      variant: 'danger',
      onPress: () =>
        setConfirmDialog({
          kind: 'delete',
          ids: Array.from(selectedIds),
          label: `确认删除已选 ${selectedIds.size} 个分类？已有文章会保留并移除分类关联。`,
        }),
    });
  }

  return (
    <SafeAreaView style={[styles.page, { backgroundColor: colors.background }]}>
      <ToastPill message={toast?.message} tone={toast?.tone} />

      <View style={[styles.header, { borderBottomColor: colors.hairline }]}>
        <PressableScale
          accessibilityRole="button"
          accessibilityLabel="返回"
          onPress={() => (router.canGoBack() ? router.back() : router.replace(DASHBOARD_HREF))}
          style={styles.backButton}>
          <SymbolView
            name={{ ios: 'chevron.left', android: 'arrow_back' }}
            size={20}
            tintColor={colors.text}
            accessible={false}
          />
        </PressableScale>
        <View style={styles.headerTitleWrap}>
          <ThemedText accessibilityRole="header" type="heading" numberOfLines={1} style={styles.headerTitle}>
            分类管理
          </ThemedText>
          {!loading && !error && (
            <ThemedText type="caption" themeColor="textMuted">
              共 {total} 条
            </ThemedText>
          )}
        </View>
        <View style={styles.headerActions}>
          {canUpdate && (
            <ToolbarButton icon="sort" label="调整分类排序" onPress={() => setSortOpen(true)} />
          )}
          {canCreate && (
            <PressableScale
              accessibilityRole="button"
              accessibilityLabel="新建分类"
              onPress={openCreateForm}
              style={[styles.headerPrimaryChip, { backgroundColor: colors.action }]}>
              <ThemedText type="small" style={[styles.headerChipText, { color: colors.actionText }]}>
                新建
              </ThemedText>
            </PressableScale>
          )}
        </View>
      </View>

      <ScrollView
        keyboardShouldPersistTaps="handled"
        refreshControl={
          <RefreshControl
            refreshing={refreshing}
            onRefresh={() => void loadList(1, true)}
            tintColor={colors.text}
            colors={[colors.text]}
            progressBackgroundColor={colors.surface}
          />
        }
        contentContainerStyle={styles.content}>
        <View style={styles.toolbarRow}>
          <View
            style={[
              styles.searchBar,
              {
                backgroundColor: colors.surface,
                borderColor: searchFocused ? colors.info : colors.inputBorder,
              },
              cardShadow(isDark),
            ]}>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="搜索分类"
              onPress={submitSearch}
              style={styles.searchIcon}>
              <SymbolView
                name={{ ios: 'magnifyingglass', android: 'search' }}
                size={17}
                tintColor={searchFocused ? colors.text : colors.textMuted}
                accessible={false}
              />
            </Pressable>
            <TextInput
              accessibilityLabel="搜索分类名称"
              placeholder="搜索分类名称"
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
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="清除搜索"
                onPress={clearSearch}
                style={styles.clearIcon}>
                <SymbolView
                  name={{ ios: 'xmark.circle.fill', android: 'close' }}
                  size={16}
                  tintColor={colors.textMuted}
                  accessible={false}
                />
              </Pressable>
            )}
          </View>

          <ToolbarButton icon="filter" label="筛选分类" count={statusFilter !== null ? 1 : 0} onPress={openFilterDrawer} />

          {canBatch && (
            <ToolbarButton
              icon={selecting ? 'close' : 'select'}
              label={selecting ? '退出多选' : '多选分类'}
              active={selecting}
              onPress={() => (selecting ? exitSelection() : setSelecting(true))}
            />
          )}
        </View>

        {hasActiveFilter && (
          <View style={styles.activeFilterRow}>
            {statusFilter !== null && (
              <AdminBadge label={statusFilter === 1 ? '状态：展示中' : '状态：已隐藏'} tone="neutral" pill />
            )}
            {keyword.length > 0 && <AdminBadge label={`关键词：${keyword}`} tone="neutral" pill />}
            <PressableScale
              accessibilityRole="button"
              accessibilityLabel="重置筛选"
              onPress={resetAllFilters}
              style={styles.resetLink}>
              <ThemedText type="caption" themeColor="textSecondary" style={styles.resetLinkText}>
                重置筛选
              </ThemedText>
            </PressableScale>
          </View>
        )}

        {selecting && canBatch && (
          <SelectionBar
            selectedCount={selectedIds.size}
            allVisibleSelected={allVisibleSelected}
            busy={busyAction}
            onToggleSelectAll={toggleSelectAll}
            onExit={exitSelection}
            actions={batchActions}
          />
        )}

        {loading && rows.length === 0 && <ResourceListSkeleton label="正在加载分类" count={4} />}

        <View style={styles.listStack}>
          {rows.map((row) => {
            const selected = selectedIds.has(row.categoryId);
            return (
              <PressableScale
                key={row.categoryId}
                accessibilityRole="button"
                accessibilityLabel={`${row.categoryName}，${row.status === 1 ? '展示中' : '已隐藏'}`}
                accessibilityState={selecting ? { selected } : undefined}
                onPress={() => {
                  if (selecting) {
                    toggleRowSelection(row.categoryId);
                  } else {
                    void loadDetail(row.categoryId);
                  }
                }}
                onLongPress={() => {
                  if (!canBatch) return;
                  if (!selecting) {
                    setSelecting(true);
                    setSelectedIds(new Set([row.categoryId]));
                  } else {
                    toggleRowSelection(row.categoryId);
                  }
                }}
                style={[
                  styles.card,
                  selectionCardStyle(colors, selected),
                  cardShadow(isDark),
                ]}>
                <View style={styles.cardHeader}>
                  <View style={styles.cardTitleRow}>
                    {selecting && <SelectionCheckbox selected={selected} />}
                    <ThemedText style={styles.cardTitle} numberOfLines={1}>
                      {row.categoryName}
                    </ThemedText>
                  </View>
                  <AdminBadge
                    label={row.status === 1 ? '展示中' : '已隐藏'}
                    tone={row.status === 1 ? 'success' : 'neutral'}
                    dot
                  />
                </View>

                <View style={styles.metaRow}>
                  <ThemedText type="code" themeColor="textMuted" numberOfLines={1} style={styles.slugText}>
                    /{row.slug}
                  </ThemedText>
                  <ThemedText type="caption" themeColor="textMuted">
                    排序 {row.sortOrder}
                  </ThemedText>
                </View>

                {!!row.description && (
                  <ThemedText type="small" themeColor="textSecondary" numberOfLines={2}>
                    {row.description}
                  </ThemedText>
                )}
              </PressableScale>
            );
          })}
        </View>

        {!loading && error ? (
          <ResourceErrorCard message={error.message} onRetry={() => void loadList(error.page, error.pullRefresh)} />
        ) : null}

        {!loading && !error && rows.length === 0 && (
          <ResourceEmptyCard
            icon={{ ios: 'folder', android: 'folder' }}
            title={hasActiveFilter ? '没有匹配的分类' : '暂无分类'}
            actionLabel={hasActiveFilter ? '重置筛选' : undefined}
            onAction={hasActiveFilter ? resetAllFilters : undefined}
          />
        )}

        {!loading && !error && page < totalPages && (
          <ActionButton label="加载更多" variant="secondary" onPress={() => void loadList(page + 1)} />
        )}
      </ScrollView>

      {filterOpen && (
        <FilterDrawer
          title="筛选分类"
          close={() => setFilterOpen(false)}
          onReset={resetAllFilters}
          onApply={applyFilterDrawer}>
          <FilterOptionGroup
            label="展示状态"
            options={STATUS_OPTIONS}
            value={draftStatus}
            onChange={setDraftStatus}
          />
        </FilterDrawer>
      )}

      {detailTargetId && (
        <BottomSheet title="分类详情" close={closeDetail} compact>
          {detailLoading && (
            <View style={styles.sheetLoading}>
              <ActivityIndicator size="small" color={colors.text} />
              <ThemedText type="small" themeColor="textSecondary">
                正在读取分类详情…
              </ThemedText>
            </View>
          )}
          {!detailLoading && detailError ? (
            <ResourceErrorCard message={detailError} onRetry={() => void loadDetail(detailTargetId)} />
          ) : null}
          {!detailLoading && detailData && (
            <View style={styles.detailBody}>
              <DetailCard>
                <DetailRow label="分类名称" value={detailData.category.categoryName} />
                <DetailRow label="URL 标识" value={detailData.category.slug} mono />
                <DetailRow label="展示状态">
                  <AdminBadge
                    label={detailData.category.status === 1 ? '展示中' : '已隐藏'}
                    tone={detailData.category.status === 1 ? 'success' : 'neutral'}
                    dot
                  />
                </DetailRow>
                <DetailRow label="排序权重" value={detailData.category.sortOrder} mono />
                <DetailRow label="描述" value={detailData.category.description || '未填写'} />
                <DetailRow label="创建时间" value={formatUtcTime(detailData.category.createTime)} mono />
                <DetailRow label="更新时间" value={formatUtcTime(detailData.category.updateTime)} mono />
              </DetailCard>

              {(canUpdate || canDelete) && (
                <ActionRow style={styles.detailActions}>
                  {canUpdate && (
                    <ActionButton
                      label="编辑"
                      onPress={() => openEditForm(detailData.category, detailData.revision)}
                      style={styles.detailBtn}
                    />
                  )}
                  {canUpdate && (
                    <ActionButton
                      label={detailData.category.status === 1 ? '隐藏' : '展示'}
                      variant={detailData.category.status === 1 ? 'warning' : 'success'}
                      onPress={() =>
                        setConfirmDialog({
                          kind: 'status',
                          ids: [detailData.category.categoryId],
                          status: detailData.category.status === 1 ? 0 : 1,
                          label: `确认${detailData.category.status === 1 ? '隐藏' : '展示'}分类「${detailData.category.categoryName}」？`,
                        })
                      }
                      style={styles.detailBtn}
                    />
                  )}
                  {canDelete && (
                    <ActionButton
                      label="删除"
                      variant="danger"
                      onPress={() =>
                        setConfirmDialog({
                          kind: 'delete',
                          ids: [detailData.category.categoryId],
                          label: `确认删除分类「${detailData.category.categoryName}」？已有文章会保留并移除分类关联。`,
                        })
                      }
                      style={styles.detailBtn}
                    />
                  )}
                </ActionRow>
              )}
            </View>
          )}
        </BottomSheet>
      )}

      {formOpen && (
        <BottomSheet
          title={form.id ? '编辑分类' : '新建分类'}
          dismissDisabled={formSaving || reloadingConflict}
          close={() => setFormOpen(false)}>
          {editConflict && (
            <View style={[styles.conflictBox, { backgroundColor: colors.surface, borderColor: colors.danger }]}>
              <ThemedText type="smallBold" themeColor="danger">
                内容已更新，请核对后再保存
              </ThemedText>
              <ThemedText type="caption" themeColor="textSecondary">
                你的当前输入已保留。可重新读取最新记录版本后继续保存，或改用服务器最新内容。
              </ThemedText>
              <ActionRow style={styles.conflictActions}>
                <ActionButton
                  label={reloadingConflict ? '读取中…' : '重读最新并保留输入'}
                  variant="secondary"
                  disabled={reloadingConflict}
                  onPress={() => void reloadConflictDetail(false)}
                  style={styles.conflictBtn}
                />
                <ActionButton
                  label="改用服务器最新"
                  variant="secondary"
                  disabled={reloadingConflict}
                  onPress={() => void reloadConflictDetail(true)}
                  style={styles.conflictBtn}
                />
              </ActionRow>
            </View>
          )}

          {conflictServerData && (
            <View style={[styles.serverHint, { backgroundColor: colors.backgroundElement }]}>
              <ThemedText type="caption" themeColor="textSecondary">
                服务器最新：{conflictServerData.categoryName}（/{conflictServerData.slug}，排序{' '}
                {conflictServerData.sortOrder}）
              </ThemedText>
            </View>
          )}

          {formError && !editConflict ? (
            <ThemedText accessibilityRole="alert" type="small" themeColor="danger">
              {formError}
            </ThemedText>
          ) : null}

          <View style={styles.field}>
            <ThemedText type="smallBold" themeColor="textSecondary">
              分类名称
            </ThemedText>
            <TextInput
              accessibilityLabel="分类名称"
              placeholder="例如 技术笔记"
              placeholderTextColor={colors.textMuted}
              maxLength={64}
              value={form.categoryName}
              onChangeText={(value) => setForm((current) => ({ ...current, categoryName: value }))}
              style={[
                styles.input,
                { backgroundColor: colors.surface, borderColor: isDark ? colors.inputBorder : colors.hairline, color: colors.text },
              ]}
            />
          </View>

          <View style={styles.field}>
            <ThemedText type="smallBold" themeColor="textSecondary">
              URL 标识
            </ThemedText>
            <TextInput
              accessibilityLabel="URL 标识"
              placeholder="例如 technology"
              placeholderTextColor={colors.textMuted}
              autoCapitalize="none"
              autoCorrect={false}
              maxLength={100}
              value={form.slug}
              onChangeText={(value) => setForm((current) => ({ ...current, slug: value }))}
              style={[
                styles.input,
                {
                  backgroundColor: colors.surface,
                  borderColor: isDark ? colors.inputBorder : colors.hairline,
                  color: colors.text,
                  fontFamily: Fonts.mono,
                },
              ]}
            />
          </View>

          <View style={styles.field}>
            <ThemedText type="smallBold" themeColor="textSecondary">
              描述（选填）
            </ThemedText>
            <TextInput
              accessibilityLabel="分类描述"
              placeholder="留空可清除已有描述"
              placeholderTextColor={colors.textMuted}
              maxLength={255}
              multiline
              numberOfLines={3}
              textAlignVertical="top"
              value={form.description}
              onChangeText={(value) => setForm((current) => ({ ...current, description: value }))}
              style={[
                styles.textarea,
                { backgroundColor: colors.surface, borderColor: isDark ? colors.inputBorder : colors.hairline, color: colors.text },
              ]}
            />
          </View>

          <View style={styles.field}>
            <ThemedText type="smallBold" themeColor="textSecondary">
              排序权重
            </ThemedText>
            <TextInput
              accessibilityLabel="排序权重"
              placeholder="0"
              placeholderTextColor={colors.textMuted}
              keyboardType="numbers-and-punctuation"
              value={form.sortOrder}
              onChangeText={(value) => setForm((current) => ({ ...current, sortOrder: value }))}
              style={[
                styles.input,
                { backgroundColor: colors.surface, borderColor: isDark ? colors.inputBorder : colors.hairline, color: colors.text },
              ]}
            />
          </View>

          <View style={[styles.switchRow, { backgroundColor: colors.surface, borderColor: colors.hairline }]}>
            <View style={styles.switchCopy}>
              <ThemedText type="smallBold">展示分类</ThemedText>
              <ThemedText type="caption" themeColor="textMuted">
                隐藏后不在博客前台展示，不影响已有文章发布状态
              </ThemedText>
            </View>
            <ElasticSwitch
              accessibilityLabel="展示分类"
              value={form.status === 1}
              disabled={formSaving || (Boolean(form.id) && !canUpdate)}
              onValueChange={(next) => setForm((current) => ({ ...current, status: next ? 1 : 0 }))}
            />
          </View>

          <View style={styles.formFooter}>
            <ActionButton
              label="取消"
              variant="secondary"
              disabled={formSaving}
              onPress={() => setFormOpen(false)}
              style={styles.formBtn}
            />
            <ActionButton
              label={formSaving ? '正在保存…' : '保存分类'}
              disabled={formSaving || editConflict}
              onPress={() => void handleSaveForm()}
              style={styles.formBtn}
            />
          </View>
        </BottomSheet>
      )}

      {sortOpen && generation && (
        <ManualOrderSheet
          title="调整分类排序"
          generation={generation}
          loadOrder={readCategorySortOrder}
          saveOrder={saveCategorySortOrder}
          onSessionEnded={() => void restore()}
          onSaved={() => {
            showToast('排序已保存');
            void loadList(1);
          }}
          close={() => setSortOpen(false)}
        />
      )}

      {confirmDialog && (
        <BottomSheet
          title={confirmDialog.kind === 'delete' ? '删除分类' : '状态变更'}
          dismissDisabled={!!busyAction}
          close={() => setConfirmDialog(null)}
          compact>
          <ThemedText type="small" themeColor="textSecondary" style={styles.confirmText}>
            {confirmDialog.label}
          </ThemedText>
          <View style={styles.formFooter}>
            <ActionButton
              label="取消"
              variant="secondary"
              disabled={busyAction}
              onPress={() => setConfirmDialog(null)}
              style={styles.formBtn}
            />
            <ActionButton
              label={busyAction ? '处理中…' : confirmDialog.kind === 'delete' ? '确认删除' : '确认'}
              variant={confirmationVariant}
              disabled={busyAction}
              onPress={() => void executeConfirmedAction()}
              style={styles.formBtn}
            />
          </View>
        </BottomSheet>
      )}
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  page: {
    flex: 1,
  },
  header: {
    minHeight: 54,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 8,
    gap: 8,
    borderBottomWidth: StyleSheet.hairlineWidth,
  },
  backButton: {
    width: 44,
    height: 44,
    alignItems: 'center',
    justifyContent: 'center',
  },
  headerTitleWrap: {
    flex: 1,
    gap: 1,
  },
  headerTitle: {
    fontSize: 17,
    fontWeight: '600',
  },
  headerActions: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
    paddingRight: 4,
  },
  headerPrimaryChip: {
    minHeight: 48,
    paddingHorizontal: 12,
    paddingVertical: 8,
    borderRadius: Radii.pill,
    alignItems: 'center',
    justifyContent: 'center',
  },
  headerChipText: {
    lineHeight: 20,
    includeFontPadding: false,
    fontWeight: '600',
  },
  content: {
    width: '100%',
    maxWidth: MaxContentWidth,
    alignSelf: 'center',
    padding: 16,
    gap: 12,
    paddingBottom: 32,
  },
  toolbarRow: {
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
    width: 42,
    height: 46,
    alignItems: 'center',
    justifyContent: 'center',
  },
  searchInput: {
    flex: 1,
    minHeight: 46,
    fontSize: 14.5,
    paddingVertical: 0,
  },
  clearIcon: {
    width: 40,
    height: 46,
    alignItems: 'center',
    justifyContent: 'center',
  },
  activeFilterRow: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    alignItems: 'center',
    gap: 8,
  },
  resetLink: {
    paddingHorizontal: 6,
    paddingVertical: 4,
  },
  resetLinkText: {
    textDecorationLine: 'underline',
  },
  listStack: {
    gap: 10,
  },
  card: {
    borderRadius: Radii.card,
    borderWidth: 1,
    padding: 15,
    gap: 8,
  },
  cardHeader: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 10,
  },
  cardTitleRow: {
    flex: 1,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
  },
  checkbox: {
    width: 22,
    height: 22,
    borderRadius: 6,
    borderWidth: 1.5,
    alignItems: 'center',
    justifyContent: 'center',
  },
  cardTitle: {
    flex: 1,
    fontSize: 16,
    fontWeight: '600',
  },
  metaRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 10,
  },
  slugText: {
    flex: 1,
  },
  sheetLoading: {
    paddingVertical: 28,
    alignItems: 'center',
    gap: 10,
  },
  detailBody: {
    gap: 14,
  },
  detailActions: {
    gap: 8,
  },
  detailBtn: {
    flexGrow: 1,
    minWidth: 48,
  },
  conflictBox: {
    borderRadius: Radii.card,
    borderWidth: 1,
    padding: 12,
    gap: 8,
  },
  conflictActions: {
    gap: 8,
    paddingTop: 2,
  },
  conflictBtn: {
    flexGrow: 1,
    minHeight: 42,
    paddingHorizontal: 10,
  },
  serverHint: {
    borderRadius: Radii.inner,
    padding: 10,
  },
  field: {
    gap: 6,
  },
  input: {
    minHeight: 46,
    borderRadius: 12,
    borderWidth: 1,
    paddingHorizontal: 12,
    fontSize: 14.5,
  },
  textarea: {
    minHeight: 84,
    borderRadius: 12,
    borderWidth: 1,
    paddingHorizontal: 12,
    paddingVertical: 10,
    fontSize: 14.5,
  },
  switchRow: {
    borderRadius: Radii.card,
    borderWidth: 1,
    padding: 12,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 12,
  },
  switchCopy: {
    flex: 1,
    gap: 2,
  },
  formFooter: {
    flexDirection: 'row',
    gap: 10,
    paddingTop: 4,
  },
  formBtn: {
    flex: 1,
  },
  confirmText: {
    lineHeight: 21,
  },
});
