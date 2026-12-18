import { ActionRow } from '@/components/action-row';
import { router, useFocusEffect } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Pressable, StyleSheet, TextInput, View } from 'react-native';

import {
  batchPermanentDeleteArticles,
  batchRecycleArticles,
  batchRestoreArticles,
  batchUpdateArticleStatus,
  prepareArticleBatchItems,
  readArticle,
  readArticles,
  type ArticleDetail,
  type ArticleRow,
  type ArticleFilters,
} from '@/api/article';
import { AdminBadge } from '@/components/admin-badge';
import { AdminScreen } from '@/components/admin-screen';
import { DetailCard, DetailRow } from '@/components/detail-card';
import { BottomSheet } from '@/components/bottom-sheet';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ResourceEmptyCard, ResourceErrorCard, ResourceListSkeleton, type ResourcePageError } from '@/components/resource-state-view';
import { SegmentedControl } from '@/components/segmented-control';
import { SelectionBar, SelectionCheckbox, selectionCardStyle, type SelectionAction } from '@/components/selection-bar';
import { ThemedText } from '@/components/themed-text';
import { ToolbarButton, type ToolbarAction } from '@/components/toolbar-button';
import { ToastPill, type ToastTone } from '@/components/toast-pill';
import { cardShadow, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { hasNextPage, isSessionEnded, SessionError, sessionErrorText } from '@/lib/api-client';
import { canBrowseArticles, hasPermission, useSession } from '@/session/session';

import { ArticlePreview } from './article-preview';
import { ArticleFilterDrawer, emptyArticleFilters } from './article-filter-drawer';

const statusLabels = ['草稿', '已发布', '已下架'] as const;
const statusTones = ['pending', 'success', 'bronze'] as const;
const articleTypeLabels = { 1: '原创', 2: '转载', 3: '翻译' } as const;
const articleTypeTones = { 1: 'teal', 2: 'sky', 3: 'indigo' } as const;

type ConfirmAction =
  | { kind: 'publish'; ids: string[] }
  | { kind: 'unpublish'; ids: string[] }
  | { kind: 'recycle'; ids: string[] }
  | { kind: 'restore'; ids: string[] }
  | { kind: 'purge'; ids: string[] };

/** 文章管理页面：支持正常文章与回收站切换、搜索筛选、多选批处理、详情预览及状态流转。 */
export default function ArticlesScreen() {
  const colors = useTheme();
  const isDark = colors.isDark;
  const { state, restore } = useSession();
  const account = state.phase === 'ready' && canBrowseArticles(state.account) ? state.account : undefined;
  const generation = account?.generation;

  const canCreate = !!account && hasPermission(account, 'blog:article:create');
  const canPublish = !!account && hasPermission(account, 'blog:article:publish');
  const canDelete = !!account && hasPermission(account, 'blog:article:delete');
  const canRestore = !!account && hasPermission(account, 'blog:article:restore');
  const canPurge = !!account && canDelete && hasPermission(account, 'blog:article:purge');
  const queryCategories = !!account && hasPermission(account, 'blog:category:query');
  const queryTags = !!account && hasPermission(account, 'blog:tag:query');

  function canOperateArticle(permission: string, authorId?: string) {
    if (!account) return false;
    const scope = account.capabilities.dataScopes[permission];
    return scope === 'ALL' || (scope === 'SELF' && !!authorId && authorId === account.user.userId);
  }

  const [trash, setTrash] = useState(false);
  const [filters, setFilters] = useState(emptyArticleFilters);
  const [search, setSearch] = useState('');
  const [searchFocused, setSearchFocused] = useState(false);
  const [keyword, setKeyword] = useState('');

  const [filterOpen, setFilterOpen] = useState(false);

  const [rows, setRows] = useState<ArticleRow[]>([]);
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState('0');
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<ResourcePageError>();

  const [selecting, setSelecting] = useState(false);
  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const [batchBusy, setBatchBusy] = useState(false);
  const [confirmAction, setConfirmAction] = useState<ConfirmAction | null>(null);

  const [detailId, setDetailId] = useState<string | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detailError, setDetailError] = useState('');
  const [detailData, setDetailData] = useState<{ data: ArticleDetail; revision: string } | null>(null);
  const [detailBusy, setDetailBusy] = useState(false);

  const [notice, setNotice] = useState<{ text: string; tone: ToastTone }>();

  const requestNumber = useRef(0);
  const detailRequest = useRef(0);
  const paging = useRef(false);

  useFocusEffect(
    useCallback(() => {
      // 离开页面时结束多选，切回来从普通列表开始。
      return () => {
        setSelecting(false);
        setSelectedIds([]);
        setConfirmAction(null);
      };
    }, []),
  );

  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(() => setNotice(undefined), 3800);
    return () => clearTimeout(timer);
  }, [notice]);

  const canAnyBatch = trash
    ? canRestore || canPurge
    : canPublish || canDelete;
  const activeSelecting = canAnyBatch && selecting;

  /** 分页加载文章列表，通过请求序号丢弃过期响应。 */
  const load = useCallback(
    async (nextPage: number, pullRefresh = false) => {
      if (!generation || paging.current) return;
      paging.current = true;
      const number = ++requestNumber.current;
      setLoading(true);
      if (pullRefresh) setRefreshing(true);
      setError(undefined);
      if (nextPage === 1 && !pullRefresh) {
        setPage(0);
        setTotalPages('0');
        setRows([]);
      }
      try {
        const result = await readArticles(generation, nextPage, filters, keyword, trash);
        if (number !== requestNumber.current) return;
        setRows((current) => (nextPage === 1 ? result.records : [...current, ...result.records]));
        if (nextPage === 1) {
          const loadedIds = new Set(result.records.map((row) => row.articleId));
          setSelectedIds((current) => current.length ? current.filter((id) => loadedIds.has(id)) : current);
        }
        setPage(nextPage);
        setTotalPages(result.totalPages);
      } catch (failure) {
        if (number !== requestNumber.current) return;
        if (isSessionEnded(failure)) void restore();
        else setError({ message: sessionErrorText(failure, '文章加载失败'), page: nextPage, pullRefresh });
      } finally {
        if (number === requestNumber.current) {
          paging.current = false;
          setLoading(false);
          setRefreshing(false);
        }
      }
    },
    [generation, keyword, restore, filters, trash],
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

  /** 重置列表分页与选中状态，并作废在途列表请求。 */
  function clearResults() {
    requestNumber.current += 1;
    paging.current = false;
    setRows([]);
    setPage(0);
    setTotalPages('0');
    setError(undefined);
    setLoading(true);
    setSelectedIds([]);
  }

  /** 提交搜索关键词，关键词变化时重置并重新查询。 */
  function submitSearch() {
    const text = search.trim();
    if (text === keyword) return;
    clearResults();
    setKeyword(text);
  }

  /** 清空搜索框并在存在有效关键词时刷新列表。 */
  function clearSearch() {
    setSearch('');
    if (!keyword) return;
    clearResults();
    setKeyword('');
  }

  /** 在正常文章与回收站之间切换并重置多选与列表状态。 */
  function switchTrash(nextTrash: boolean) {
    if (nextTrash === trash) return;
    clearResults();
    setSelecting(false);
    setTrash(nextTrash);
  }

  /** 应用筛选条件，变化时回到第一页并清空多选。 */
  function applyFilter(next: ArticleFilters) {
    setFilterOpen(false);
    if (Object.keys(next).every((key) => next[key as keyof ArticleFilters] === filters[key as keyof ArticleFilters])) return;
    clearResults();
    setFilters(next);
  }

  /** 重置抽屉内的筛选条件，保留外层搜索关键词。 */
  function resetFilter() {
    setFilterOpen(false);
    if (!activeFilterCount) return;
    clearResults();
    setFilters(emptyArticleFilters);
  }

  /** 拉取单篇文章完整详情并在底部抽屉展示。 */
  const openDetail = useCallback(
    async (id: string) => {
      if (!generation) return;
      const attempt = ++detailRequest.current;
      setDetailId(id);
      setDetailData(null);
      setDetailError('');
      setDetailLoading(true);
      try {
        const result = await readArticle(generation, id);
        if (attempt !== detailRequest.current) return;
        setDetailData(result);
      } catch (failure) {
        if (attempt !== detailRequest.current) return;
        if (isSessionEnded(failure)) {
          setDetailId(null);
          void restore();
        } else {
          setDetailError(sessionErrorText(failure, '文章详情加载失败'));
        }
      } finally {
        if (attempt === detailRequest.current) {
          setDetailLoading(false);
        }
      }
    },
    [generation, restore],
  );

  /** 切换单篇文章的选中状态。 */
  function toggleSelected(id: string) {
    setSelectedIds((current) => (current.includes(id) ? current.filter((item) => item !== id) : [...current, id]));
  }

  const allVisibleSelected = rows.length > 0 && rows.every((row) => selectedIds.includes(row.articleId));

  /** 全选或取消全选当前已加载的文章。 */
  function toggleSelectAll() {
    if (allVisibleSelected) {
      setSelectedIds([]);
    } else {
      setSelectedIds(rows.map((row) => row.articleId));
    }
  }

  /** 详情操作使用用户看到的版本，多选列表才需要逐条查询。 */
  function prepareTargets(generation: string, ids: string[], attempt: number) {
    if (detailData && detailId && ids.length === 1 && ids[0] === detailId && detailData.data.articleId === detailId) {
      return [{ id: detailId, revision: detailData.revision }];
    }
    return prepareArticleBatchItems(generation, ids, () => attempt !== requestNumber.current);
  }

  /** 批量发布或下架文章，按已确认的版本提交。 */
  async function executeBatchStatus(ids: string[], targetStatus: 1 | 2) {
    if (!generation || ids.length === 0) return;
    const op = requestNumber.current;
    setBatchBusy(true);
    setDetailBusy(true);
    try {
      // 1. 核对目标文章版本号并提交批量状态变更。
      const items = await prepareTargets(generation, ids, op);
      if (op !== requestNumber.current) {
        return;
      }
      await batchUpdateArticleStatus(generation, items, targetStatus);
      // 2. 清理多选状态，并同步刷新关联详情与列表首页。
      setNotice({
        text: targetStatus === 1 ? `已发布 ${ids.length} 篇文章` : `已下架 ${ids.length} 篇文章`,
        tone: 'success',
      });
      setSelectedIds([]);
      setSelecting(false);
      if (detailId && ids.includes(detailId)) {
        await openDetail(detailId);
      }
      await load(1, true);
    } catch (failure) {
      if (failure instanceof SessionError && failure.code === 'ABORTED') {
        return;
      }
      if (failure instanceof SessionError && failure.code === 'REVISION_CONFLICT' && detailId) {
        await openDetail(detailId);
      }
      if (isSessionEnded(failure)) {
        void restore();
      } else {
        setNotice({ text: sessionErrorText(failure, '更新文章状态失败'), tone: 'error' });
      }
    } finally {
      setBatchBusy(false);
      setDetailBusy(false);
    }
  }

  /** 执行已二次确认的发布、下架、移入回收站、恢复或永久删除操作。 */
  async function executeConfirmedAction() {
    if (!generation || !confirmAction) return;
    const action = confirmAction;
    setConfirmAction(null);
    if (action.kind === 'publish' || action.kind === 'unpublish') {
      await executeBatchStatus(action.ids, action.kind === 'publish' ? 1 : 2);
      return;
    }
    const op = requestNumber.current;
    setBatchBusy(true);
    setDetailBusy(true);
    try {
      // 1. 核对目标文章版本并按操作类型调用对应批量接口。
      const items = await prepareTargets(generation, action.ids, op);
      if (op !== requestNumber.current) {
        return;
      }
      if (action.kind === 'recycle') {
        await batchRecycleArticles(generation, items);
        setNotice({ text: `已将 ${action.ids.length} 篇文章移入回收站`, tone: 'warning' });
      } else if (action.kind === 'restore') {
        await batchRestoreArticles(generation, items);
        setNotice({ text: `已恢复 ${action.ids.length} 篇文章（当前为已下架状态）`, tone: 'success' });
      } else {
        await batchPermanentDeleteArticles(generation, items);
        setNotice({ text: `已永久删除 ${action.ids.length} 篇文章及关联数据`, tone: 'warning' });
      }
      // 2. 清理多选与关联详情抽屉，随后刷新列表首页。
      setSelectedIds([]);
      setSelecting(false);
      if (detailId && action.ids.includes(detailId)) {
        setDetailId(null);
        setDetailData(null);
      }
      await load(1, true);
    } catch (failure) {
      if (failure instanceof SessionError && failure.code === 'ABORTED') {
        return;
      }
      if (failure instanceof SessionError && failure.code === 'REVISION_CONFLICT' && detailId) {
        await openDetail(detailId);
      }
      if (isSessionEnded(failure)) {
        void restore();
      } else {
        setNotice({ text: sessionErrorText(failure, '操作失败，请刷新后重试'), tone: 'error' });
      }
    } finally {
      setBatchBusy(false);
      setDetailBusy(false);
    }
  }

  const selectionActions: SelectionAction[] = trash
    ? [
        ...(canRestore
          ? [
              {
                key: 'restore',
                label: '恢复',
                variant: 'success' as const,
                onPress: () => setConfirmAction({ kind: 'restore', ids: [...selectedIds] }),
              },
            ]
          : []),
        ...(canPurge
          ? [
              {
                key: 'purge',
                label: '永久删除',
                variant: 'danger' as const,
                onPress: () => setConfirmAction({ kind: 'purge', ids: [...selectedIds] }),
              },
            ]
          : []),
      ]
    : [
        ...(canPublish
          ? [
              {
                key: 'publish',
                label: '发布',
                variant: 'success' as const,
                onPress: () => setConfirmAction({ kind: 'publish', ids: [...selectedIds] }),
              },
              {
                key: 'unpublish',
                label: '下架',
                variant: 'warning' as const,
                onPress: () => {
                  const hasDraft = selectedIds.some((id) => rows.find((row) => row.articleId === id)?.status === 0);
                  if (hasDraft) {
                    setNotice({ text: '草稿不能直接下架，请只选择已发布或已下架的文章', tone: 'warning' });
                    return;
                  }
                  setConfirmAction({ kind: 'unpublish', ids: [...selectedIds] });
                },
              },
            ]
          : []),
        ...(canDelete
          ? [
              {
                key: 'recycle',
                label: '回收站',
                accessibilityLabel: '移入回收站',
                variant: 'danger' as const,
                onPress: () => setConfirmAction({ kind: 'recycle', ids: [...selectedIds] }),
              },
            ]
          : []),
      ];

  const activeFilterCount = Object.values(filters).filter((value) => value !== null && value !== '').length;

  if (!account) return null;

  /** 退出多选并清空已选项。 */
  function exitSelection() {
    setSelecting(false);
    setSelectedIds([]);
  }

  const filterAction = {
    icon: 'filter',
    label: '筛选条件',
    count: activeFilterCount,
    onPress: () => setFilterOpen(true),
  } satisfies ToolbarAction;

  return (
    <>
    <AdminScreen
      title="文章"
      primary={canCreate && !trash && { label: '新建', onPress: () => router.push('/article-editor') }}
      secondary={[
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
      <SegmentedControl
        value={trash ? 'trash' : 'normal'}
        onChange={(next) => switchTrash(next === 'trash')}
        options={[
          { value: 'normal', label: '正常文章', accessibilityLabel: '正常文章' },
          { value: 'trash', label: '回收站', accessibilityLabel: '回收站' },
        ]}
      />

      <View style={styles.searchRow}>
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
            accessibilityLabel="搜索"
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
            accessibilityLabel="搜索文章"
            placeholder="搜索文章标题或摘要"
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

        <ToolbarButton {...filterAction} text="筛选" />
      </View>

      {activeSelecting && (
        <SelectionBar
          selectedCount={selectedIds.length}
          allVisibleSelected={allVisibleSelected}
          busy={batchBusy}
          onToggleSelectAll={toggleSelectAll}
          onClear={() => setSelectedIds([])}
          actions={selectionActions}
        />
      )}

      {loading && rows.length === 0 && <ResourceListSkeleton label="正在加载文章" />}

      <View style={styles.listStack}>
        {rows.map((row) => {
          const checked = selectedIds.includes(row.articleId);
          return (
            <PressableScale
              key={row.articleId}
              accessibilityRole="button"
              accessibilityLabel={row.title}
              accessibilityState={selecting ? { selected: checked } : undefined}
              onPress={() => {
                if (selecting) {
                  toggleSelected(row.articleId);
                } else {
                  void openDetail(row.articleId);
                }
              }}
              onLongPress={() => {
                if (!canAnyBatch) return;
                setSelecting(true);
                setSelectedIds((current) =>
                  current.includes(row.articleId) ? current : [...current, row.articleId],
                );
              }}
              style={[
                styles.card,
                selectionCardStyle(colors, checked),
                cardShadow(isDark),
              ]}>
              <View style={styles.cardHeader}>
                <View style={styles.tagRow}>
                  {selecting && <SelectionCheckbox selected={checked} />}
                  <AdminBadge label={statusLabels[row.status]} tone={statusTones[row.status]} dot />
                  {trash && <AdminBadge label="回收站" tone="danger" />}
                  {row.visibility === 2 && <AdminBadge label="私密" tone="private" />}
                  {row.articleType !== 1 && <AdminBadge label={articleTypeLabels[row.articleType]} tone={articleTypeTones[row.articleType]} />}
                  {row.isTop === 1 && <AdminBadge label="置顶" tone="cyan" />}
                </View>
                <SymbolView
                  name={{ ios: 'chevron.right', android: 'chevron_right' }}
                  size={16}
                  tintColor={colors.textMuted}
                  accessible={false}
                />
              </View>
              <ThemedText style={styles.articleTitle}>{row.title}</ThemedText>
              <ThemedText type="code" themeColor="textMuted" numberOfLines={1}>
                /{row.slug}
              </ThemedText>
              {(row.category || (row.tags && row.tags.length > 0)) && (
                <View style={styles.miniTagRow}>
                  {row.category && (
                    <View style={[styles.miniTag, { backgroundColor: colors.backgroundElement }]}>
                      <ThemedText type="caption" themeColor="textSecondary" style={styles.miniTagText}>
                        {row.category.categoryName}
                      </ThemedText>
                    </View>
                  )}
                  {row.tags?.map((tag) => (
                    <View key={tag.tagId} style={[styles.miniTag, { backgroundColor: colors.backgroundElement }]}>
                      <ThemedText type="caption" themeColor="textSecondary" style={styles.miniTagText}>
                        #{tag.tagName}
                      </ThemedText>
                    </View>
                  ))}
                </View>
              )}
            </PressableScale>
          );
        })}
      </View>

      {!loading && error ? (
        <ResourceErrorCard message={error.message} onRetry={() => void load(error.page, error.pullRefresh)} />
      ) : null}

      {!loading && !error && rows.length === 0 && (
        <ResourceEmptyCard
          icon={{ ios: trash ? 'trash' : 'doc.text', android: trash ? 'delete' : 'article' }}
          title={trash ? '回收站暂无文章' : '没有匹配的文章'}
        />
      )}

      {!loading && !error && hasNextPage(page, totalPages) && (
        <ActionButton label="加载更多" variant="secondary" onPress={() => void load(page + 1)} />
      )}

      {filterOpen && generation && (
        <ArticleFilterDrawer
          generation={generation}
          filters={filters}
          queryCategories={queryCategories}
          queryTags={queryTags}
          restore={restore}
          close={() => setFilterOpen(false)}
          reset={resetFilter}
          apply={applyFilter}
        />
      )}

      {detailId && (
        <BottomSheet
          title={detailData?.data.deletedAt ? '回收站文章详情' : '文章详情'}
          dismissDisabled={detailBusy}
          close={() => {
            detailRequest.current += 1;
            setDetailId(null);
            setDetailData(null);
            setDetailError('');
          }}>
          {detailLoading ? (
            <View style={styles.loadingBox}>
              <ActivityIndicator color={colors.text} />
              <ThemedText type="small" themeColor="textSecondary">
                正在读取文章详情…
              </ThemedText>
            </View>
          ) : detailError ? (
            <ResourceErrorCard message={detailError} onRetry={() => void openDetail(detailId)} />
          ) : detailData && generation ? (
            <View style={styles.detailStack}>
              <DetailCard>
                <DetailRow label="标题" value={detailData.data.title} />
                <DetailRow label="URL 标识" value={detailData.data.slug} mono />
                <DetailRow label="发布状态">
                  <View style={styles.tagRow}>
                    <AdminBadge label={statusLabels[detailData.data.status]} tone={statusTones[detailData.data.status]} dot />
                    {detailData.data.deletedAt && <AdminBadge label="回收站" tone="danger" />}
                    {detailData.data.isTop === 1 && <AdminBadge label="置顶" tone="cyan" />}
                  </View>
                </DetailRow>
                <DetailRow label="可见范围">
                  <AdminBadge label={detailData.data.visibility === 2 ? '私密' : '公开'}
                    tone={detailData.data.visibility === 2 ? 'private' : 'teal'} />
                </DetailRow>
                <DetailRow label="文章类型">
                  <AdminBadge label={articleTypeLabels[detailData.data.articleType]} tone={articleTypeTones[detailData.data.articleType]} />
                </DetailRow>
                {!!detailData.data.summary && <DetailRow label="摘要" value={detailData.data.summary} />}
                <DetailRow label="文章 ID" value={detailData.data.articleId} mono />
                {!!detailData.data.author?.nickname && <DetailRow label="作者" value={detailData.data.author.nickname} />}
                <DetailRow label="分类" value={detailData.data.category?.categoryName ?? '未分类'} />
                <DetailRow label="标签" value={detailData.data.tags.map((item) => `#${item.tagName}`).join(' ') || '无'} />
                {detailData.data.deletedAt && (
                  <DetailRow label="移入回收站时间" value={new Date(detailData.data.deletedAt).toLocaleString('zh-CN', { hour12: false })} mono />
                )}
              </DetailCard>

              <View style={[styles.contentBox, { borderColor: colors.hairline }]}>
                <ThemedText type="caption" themeColor="textMuted">
                  正文预览（只读）
                </ThemedText>
                <ArticlePreview
                  key={detailData.data.articleId}
                  style={styles.contentPreview}
                  body={detailData.data.markdownContent}
                  articleId={detailData.data.articleId}
                  generation={generation}
                  dark={isDark}
                  onSessionError={() => void restore()}
                />
              </View>

              {detailData.data.deletedAt ? (
                <ActionRow style={styles.detailActions}>
                  {canOperateArticle('blog:article:restore', detailData.data.authorId) && (
                    <ActionButton
                      variant="success"
                      label="恢复文章"
                      disabled={detailBusy}
                      onPress={() => setConfirmAction({ kind: 'restore', ids: [detailData.data.articleId] })}
                      style={styles.detailButton}
                    />
                  )}
                  {canOperateArticle('blog:article:delete', detailData.data.authorId) &&
                    canOperateArticle('blog:article:purge', detailData.data.authorId) && (
                    <ActionButton
                      label="永久删除"
                      variant="danger"
                      disabled={detailBusy}
                      onPress={() => setConfirmAction({ kind: 'purge', ids: [detailData.data.articleId] })}
                      style={styles.detailButton}
                    />
                  )}
                </ActionRow>
              ) : (
                <ActionRow style={styles.detailActions}>
                  {canOperateArticle('blog:article:update', detailData.data.authorId) &&
                    (detailData.data.status !== 1 || canOperateArticle('blog:article:publish', detailData.data.authorId)) && (
                    <ActionButton
                      label="编辑"
                      disabled={detailBusy}
                      onPress={() => {
                        const targetId = detailData.data.articleId;
                        setDetailId(null);
                        setDetailData(null);
                        router.push({ pathname: '/article-editor', params: { id: targetId } });
                      }}
                      style={styles.detailButton}
                    />
                  )}
                  {canOperateArticle('blog:article:publish', detailData.data.authorId) && detailData.data.status !== 1 && (
                    <ActionButton
                      label="发布"
                      variant="success"
                      disabled={detailBusy}
                      onPress={() => setConfirmAction({ kind: 'publish', ids: [detailData.data.articleId] })}
                      style={styles.detailButton}
                    />
                  )}
                  {canOperateArticle('blog:article:publish', detailData.data.authorId) && detailData.data.status === 1 && (
                    <ActionButton
                      label="下架"
                      variant="warning"
                      disabled={detailBusy}
                      onPress={() => setConfirmAction({ kind: 'unpublish', ids: [detailData.data.articleId] })}
                      style={styles.detailButton}
                    />
                  )}
                  {canOperateArticle('blog:article:delete', detailData.data.authorId) && (
                    <ActionButton
                      label="回收站"
                      accessibilityLabel="移入回收站"
                      variant="danger"
                      disabled={detailBusy}
                      onPress={() => setConfirmAction({ kind: 'recycle', ids: [detailData.data.articleId] })}
                      style={styles.detailButton}
                    />
                  )}
                </ActionRow>
              )}
            </View>
          ) : null}
        </BottomSheet>
      )}

      {confirmAction && (
        <BottomSheet hideCloseButton
          title={
            confirmAction.kind === 'publish'
              ? '发布文章'
              : confirmAction.kind === 'unpublish'
                ? '下架文章'
                : confirmAction.kind === 'recycle'
                  ? '移入回收站'
                  : confirmAction.kind === 'restore'
                    ? '恢复回收站文章'
                    : '永久删除文章'
          }
          compact
          close={() => setConfirmAction(null)}>
          <View
            style={[
              styles.warnBox,
              {
                backgroundColor:
                  confirmAction.kind === 'publish' || confirmAction.kind === 'restore'
                    ? colors.backgroundElement
                    : confirmAction.kind === 'unpublish'
                      ? colors.commentSoft
                      : colors.dangerSoft,
                borderColor:
                  confirmAction.kind === 'publish' || confirmAction.kind === 'restore'
                    ? colors.hairline
                    : confirmAction.kind === 'unpublish'
                      ? colors.commentBorder
                      : colors.dangerBorder,
              },
            ]}>
            <ThemedText
              type="small"
              themeColor={
                confirmAction.kind === 'publish' || confirmAction.kind === 'restore'
                  ? 'textSecondary'
                  : confirmAction.kind === 'unpublish'
                    ? 'comment'
                    : 'danger'
              }>
              {confirmAction.kind === 'publish'
                ? `确认发布选中的 ${confirmAction.ids.length} 篇文章？`
                : confirmAction.kind === 'unpublish'
                  ? `确认下架选中的 ${confirmAction.ids.length} 篇文章？下架后公开博客将不再展示。`
                  : confirmAction.kind === 'recycle'
                    ? `确认将选中的 ${confirmAction.ids.length} 篇文章移入回收站？移入后将从正常列表和公开博客隐藏。`
                    : confirmAction.kind === 'restore'
                      ? `确认恢复选中的 ${confirmAction.ids.length} 篇文章？恢复后文章统一为“已下架”状态，不会自动公开。`
                      : `确认永久删除选中的 ${confirmAction.ids.length} 篇文章？此操作不可撤销，文章正文、标签关联、评论、点赞与附件引用将一并清理。`}
            </ThemedText>
          </View>
          <ActionRow style={styles.detailActions}>
            <ActionButton
              label="取消"
              variant="secondary"
              onPress={() => setConfirmAction(null)}
              style={styles.detailButton}
            />
            <ActionButton
              label={
                confirmAction.kind === 'publish'
                  ? '确认发布'
                  : confirmAction.kind === 'unpublish'
                    ? '确认下架'
                    : confirmAction.kind === 'recycle'
                      ? '确认移入'
                      : confirmAction.kind === 'restore'
                        ? '确认恢复'
                        : '确认永久删除'
              }
              variant={
                confirmAction.kind === 'publish' || confirmAction.kind === 'restore'
                  ? 'success'
                  : confirmAction.kind === 'unpublish'
                    ? 'warning'
                    : 'danger'
              }
              onPress={() => void executeConfirmedAction()}
              style={styles.detailButton}
            />
          </ActionRow>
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
  cardHeader: {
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
  articleTitle: {
    fontSize: 16,
    lineHeight: 23,
    fontWeight: '600',
    letterSpacing: -0.2,
  },
  miniTagRow: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    gap: 6,
    paddingTop: 2,
  },
  miniTag: {
    paddingHorizontal: 8,
    paddingVertical: 2,
    borderRadius: 6,
  },
  miniTagText: {
    fontSize: 11.5,
  },
  loadingBox: {
    paddingVertical: 28,
    alignItems: 'center',
    gap: 10,
  },
  detailStack: {
    gap: 12,
  },
  contentBox: {
    borderRadius: Radii.control,
    borderWidth: 1,
    padding: 12,
    gap: 6,
  },
  contentPreview: {
    height: 260,
  },
  detailActions: {
    gap: 8,
    paddingTop: 4,
  },
  detailButton: {
    flexGrow: 1,
    minHeight: 48,
  },
  warnBox: {
    borderRadius: Radii.control,
    borderWidth: 1,
    padding: 12,
  },
});
