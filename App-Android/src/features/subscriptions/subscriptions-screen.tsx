import { HeaderBackButton } from '@/components/admin-navigation-bar';
import { ActionRow } from '@/components/action-row';
import { router, useFocusEffect } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Pressable, StyleSheet, TextInput, View } from 'react-native';

import {
  batchDeleteSubscriptions,
  batchUpdateSubscriptionStatus,
  prepareSubscriptionBatchItems,
  readSubscriptionDetail,
  readSubscriptions,
  type SubscriptionItem,
  type SubscriptionStatus,
} from '@/api/subscription';
import { AdminBadge, type BadgeTone } from '@/components/admin-badge';
import { AdminScreen } from '@/components/admin-screen';
import { BottomSheet } from '@/components/bottom-sheet';
import { DetailCard, DetailRow } from '@/components/detail-card';
import { FilterDrawer, FilterOptionGroup } from '@/components/filter-drawer';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ResourceEmptyCard, ResourceErrorCard, ResourceListSkeleton, type ResourcePageError } from '@/components/resource-state-view';
import { SelectionBar, SelectionCheckbox, selectionCardStyle, type SelectionAction } from '@/components/selection-bar';
import { ThemedText } from '@/components/themed-text';
import { ToolbarButton } from '@/components/toolbar-button';
import { ToastPill, type ToastTone } from '@/components/toast-pill';
import { DASHBOARD_HREF } from '@/constants/routes';
import { cardShadow, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { hasNextPage, isSessionEnded, SessionError, sessionErrorText } from '@/lib/api-client';
import { canBrowseSubscriptions, hasAllScope, useSession } from '@/session/session';

const statusLabels: Record<SubscriptionStatus, string> = { 0: '待验证', 1: '已订阅', 2: '已退订' };
const statusTones: Record<SubscriptionStatus, BadgeTone> = { 0: 'pending', 1: 'success', 2: 'danger' };

/** 邮件订阅管理页面，支持按邮箱和状态筛选、查看详情以及批量切换订阅状态与删除。 */
export default function SubscriptionsScreen() {
  const colors = useTheme();
  const isDark = colors.isDark;
  const { state, restore } = useSession();
  const account = state.phase === 'ready' && canBrowseSubscriptions(state.account) ? state.account : undefined;
  const generation = account?.generation;

  const canUpdate = !!account && hasAllScope(account, 'blog:rss:update');
  const canDelete = !!account && hasAllScope(account, 'blog:rss:delete');

  const [search, setSearch] = useState('');
  const [searchFocused, setSearchFocused] = useState(false);
  const [emailFilter, setEmailFilter] = useState('');
  const [statusFilter, setStatusFilter] = useState<SubscriptionStatus | null>(null);
  const [userIdFilter, setUserIdFilter] = useState('');

  const [filterOpen, setFilterOpen] = useState(false);
  const [draftStatus, setDraftStatus] = useState<SubscriptionStatus | null>(null);
  const [draftUserId, setDraftUserId] = useState('');
  const [filterError, setFilterError] = useState('');

  const [rows, setRows] = useState<SubscriptionItem[]>([]);
  const [total, setTotal] = useState('0');
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState('0');
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<ResourcePageError>();

  const [selecting, setSelecting] = useState(false);
  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const [batchBusy, setBatchBusy] = useState(false);
  const [confirmDeleteIds, setConfirmDeleteIds] = useState<string[] | null>(null);

  const [detailId, setDetailId] = useState<string | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detailError, setDetailError] = useState('');
  const [detailData, setDetailData] = useState<{ subscription: SubscriptionItem; revision: string } | null>(null);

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

  /** 按当前邮箱、用户 ID 与状态条件分页加载订阅列表。 */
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
        setTotalPages('0');
        setRows([]);
      }
      try {
        // 2. 请求邮件订阅分页接口，仅在仍是最新请求时写入状态。
        const result = await readSubscriptions(generation, {
          page: nextPage,
          pageSize: 20,
          email: emailFilter || undefined,
          userId: userIdFilter || undefined,
          status: statusFilter,
        });
        if (attempt !== requestNumber.current) return;
        setRows((current) => (nextPage === 1 ? result.records : [...current, ...result.records]));
        if (nextPage === 1) {
          const loadedIds = new Set(result.records.map((row) => row.subscriptionId));
          setSelectedIds((current) => current.length ? current.filter((id) => loadedIds.has(id)) : current);
        }
        setTotal(result.total);
        setPage(result.page);
        setTotalPages(result.totalPages);
      } catch (failure) {
        // 3. 会话失效时触发恢复，其余错误展示在列表错误卡片中。
        if (attempt !== requestNumber.current) return;
        if (isSessionEnded(failure)) void restore();
        else setError({ message: sessionErrorText(failure, '邮件订阅加载失败'), page: nextPage, pullRefresh });
      } finally {
        if (attempt === requestNumber.current) {
          paging.current = false;
          setLoading(false);
          setRefreshing(false);
        }
      }
    },
    [emailFilter, generation, restore, statusFilter, userIdFilter],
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
    setTotalPages('0');
    setError(undefined);
    setLoading(true);
    setSelectedIds([]);
  }

  /** 提交邮箱搜索条件并触发列表重载。 */
  function submitSearch() {
    const text = search.trim();
    if (text === emailFilter) return;
    clearResults();
    setEmailFilter(text);
  }

  /** 清空邮箱搜索输入并在存在已生效条件时重置列表。 */
  function clearSearch() {
    setSearch('');
    if (!emailFilter) return;
    clearResults();
    setEmailFilter('');
  }

  /** 打开筛选抽屉并同步当前生效的状态与用户 ID 条件。 */
  function openFilterDrawer() {
    setDraftStatus(statusFilter);
    setDraftUserId(userIdFilter);
    setFilterError('');
    setFilterOpen(true);
  }

  /** 应用筛选抽屉中的草稿条件并重新查询列表。 */
  function applyFilter() {
    const userId = draftUserId.trim();
    if (userId && !/^[1-9]\d{0,18}$/.test(userId)) {
      setFilterError('用户 ID 必须为正整数');
      return;
    }
    setFilterError('');
    setFilterOpen(false);
    if (draftStatus === statusFilter && userId === userIdFilter) return;
    clearResults();
    setStatusFilter(draftStatus);
    setUserIdFilter(userId);
  }

  /** 重置邮箱搜索与全部筛选条件。 */
  function resetFilter() {
    setFilterError('');
    setFilterOpen(false);
    setSearch('');
    if (!emailFilter && statusFilter === null && !userIdFilter) return;
    clearResults();
    setEmailFilter('');
    setStatusFilter(null);
    setUserIdFilter('');
  }

  /** 打开订阅详情抽屉并拉取最新记录与并发版本号。 */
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
        // 2. 拉取订阅详情，忽略已过期的并发响应。
        const result = await readSubscriptionDetail(generation, id);
        if (attempt !== detailRequest.current) return;
        setDetailData(result);
      } catch (failure) {
        if (attempt !== detailRequest.current) return;
        if (isSessionEnded(failure)) {
          setDetailId(null);
          void restore();
        } else {
          setDetailError(sessionErrorText(failure, '订阅详情加载失败'));
        }
      } finally {
        if (attempt === detailRequest.current) {
          setDetailLoading(false);
        }
      }
    },
    [generation, restore],
  );

  /** 详情操作使用用户看到的版本，多选列表才需要逐条查询。 */
  function prepareTargets(generation: string, ids: string[], attempt: number) {
    if (detailData && detailId && ids.length === 1 && ids[0] === detailId && detailData.subscription.subscriptionId === detailId) {
      return [{ id: detailId, revision: detailData.revision }];
    }
    return prepareSubscriptionBatchItems(generation, ids, () => attempt !== requestNumber.current);
  }

  /** 批量更新指定订阅记录为已订阅或已退订，按已确认的版本提交。 */
  async function executeBatchStatus(ids: string[], targetStatus: 1 | 2) {
    if (!generation || ids.length === 0) return;
    const op = requestNumber.current;
    setBatchBusy(true);
    try {
      // 1. 核对待更新记录版本并提交批量状态更新。
      const items = await prepareTargets(generation, ids, op);
      if (op !== requestNumber.current) {
        return;
      }
      await batchUpdateSubscriptionStatus(generation, items, targetStatus);
      // 2. 清理多选态，按需刷新当前详情并重载列表。
      setNotice({
        text: targetStatus === 1 ? `已启用 ${ids.length} 条订阅` : `已退订 ${ids.length} 条订阅`,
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
      if (isSessionEnded(failure)) void restore();
      else setNotice({ text: sessionErrorText(failure, '更新订阅状态失败'), tone: 'error' });
    } finally {
      setBatchBusy(false);
    }
  }

  /** 执行确认后的邮件订阅批量删除，并同步清理详情抽屉与多选状态。 */
  async function executeDelete() {
    if (!generation || !confirmDeleteIds || confirmDeleteIds.length === 0) return;
    const ids = confirmDeleteIds;
    setConfirmDeleteIds(null);
    const op = requestNumber.current;
    setBatchBusy(true);
    try {
      // 1. 核对待删除记录版本并执行批量删除。
      const items = await prepareTargets(generation, ids, op);
      if (op !== requestNumber.current) {
        return;
      }
      await batchDeleteSubscriptions(generation, items);
      // 2. 提示结果、清理多选与已删除详情，再刷新列表。
      setNotice({ text: `已删除 ${ids.length} 条邮件订阅`, tone: 'warning' });
      setSelectedIds([]);
      setSelecting(false);
      if (detailId && ids.includes(detailId)) {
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
      if (isSessionEnded(failure)) void restore();
      else setNotice({ text: sessionErrorText(failure, '删除订阅失败'), tone: 'error' });
    } finally {
      setBatchBusy(false);
    }
  }

  const allVisibleSelected = rows.length > 0 && rows.every((row) => selectedIds.includes(row.subscriptionId));

  const selectionActions: SelectionAction[] = [
    ...(canUpdate
      ? [
          {
            key: 'subscribe',
            label: '标为订阅',
            variant: 'success' as const,
            onPress: () => void executeBatchStatus([...selectedIds], 1),
          },
          {
            key: 'unsubscribe',
            label: '标为退订',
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

  const activeFilterCount = (statusFilter !== null ? 1 : 0) + (userIdFilter ? 1 : 0);

  if (!account) return null;

  /** 退出多选并清空已选项。 */
  function exitSelection() {
    setSelecting(false);
    setSelectedIds([]);
  }

  return (
    <>
    <AdminScreen
      title="邮件订阅"
      leading={<HeaderBackButton onPress={() => (router.canGoBack() ? router.back() : router.replace(DASHBOARD_HREF))} />}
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
            accessibilityLabel="搜索订阅邮箱"
            placeholder="按邮箱搜索"
            placeholderTextColor={colors.textMuted}
            autoCapitalize="none"
            maxLength={254}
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
          onToggleSelectAll={() => setSelectedIds(allVisibleSelected ? [] : rows.map((row) => row.subscriptionId))}
          onClear={() => setSelectedIds([])}
          actions={selectionActions}
        />
      )}

      {!loading && rows.length > 0 && (
        <ThemedText type="caption" themeColor="textMuted">
          共 {total} 条订阅（第 {page}/{totalPages === '0' ? '1' : totalPages} 页）
        </ThemedText>
      )}

      {loading && rows.length === 0 && <ResourceListSkeleton label="正在加载邮件订阅" />}

      <View style={styles.listStack}>
        {rows.map((row) => {
          const checked = selectedIds.includes(row.subscriptionId);
          return (
            <PressableScale
              key={row.subscriptionId}
              accessibilityRole="button"
              accessibilityLabel={row.email}
              accessibilityState={selecting ? { selected: checked } : undefined}
              onPress={() =>
                selecting
                  ? setSelectedIds((cur) =>
                      cur.includes(row.subscriptionId)
                        ? cur.filter((x) => x !== row.subscriptionId)
                        : [...cur, row.subscriptionId],
                    )
                  : void openDetail(row.subscriptionId)
              }
              onLongPress={() => {
                if (!canAnyBatch) return;
                setSelecting(true);
                setSelectedIds((cur) => (cur.includes(row.subscriptionId) ? cur : [...cur, row.subscriptionId]));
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
                </View>
                <SymbolView name={{ ios: 'chevron.right', android: 'chevron_right' }} size={16} tintColor={colors.textMuted} accessible={false} />
              </View>
              <ThemedText style={styles.itemTitle}>{row.email}</ThemedText>
              <ThemedText type="caption" themeColor="textMuted">
                用户 ID：{row.userId}
                {row.subscribeTime ? ` · 订阅于 ${new Date(row.subscribeTime).toLocaleDateString('zh-CN')}` : ''}
              </ThemedText>
            </PressableScale>
          );
        })}
      </View>

      {!loading && error ? <ResourceErrorCard message={error.message} onRetry={() => void load(error.page, error.pullRefresh)} /> : null}
      {!loading && !error && rows.length === 0 && (
        <ResourceEmptyCard icon={{ ios: 'tray.full', android: 'mark_email_read' }} title="暂无邮件订阅" />
      )}
      {!loading && !error && hasNextPage(page, totalPages) && (
        <ActionButton label="加载更多" variant="secondary" onPress={() => void load(page + 1)} />
      )}

      {filterOpen && (
        <FilterDrawer
          title="筛选邮件订阅"
          error={filterError}
          close={() => setFilterOpen(false)}
          onReset={resetFilter}
          onApply={applyFilter}>
          <FilterOptionGroup
            label="订阅状态"
            value={draftStatus}
            onChange={setDraftStatus}
            options={[
              { label: '全部', value: null },
              { label: '待验证', value: 0 },
              { label: '已订阅', value: 1 },
              { label: '已退订', value: 2 },
            ]}
          />
          <View style={styles.fieldGroup}>
            <ThemedText type="smallBold" themeColor="textSecondary">
              用户 ID（可选）
            </ThemedText>
            <TextInput
              accessibilityLabel="用户 ID"
              placeholder="输入十进制用户 ID"
              placeholderTextColor={colors.textMuted}
              keyboardType="number-pad"
              value={draftUserId}
              onChangeText={setDraftUserId}
              style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
            />
          </View>
        </FilterDrawer>
      )}

      {detailId && (
        <BottomSheet
          title="订阅详情"
          compact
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
                <DetailRow label="邮箱" value={detailData.subscription.email} />
                <DetailRow label="订阅状态">
                  <AdminBadge label={statusLabels[detailData.subscription.status]} tone={statusTones[detailData.subscription.status]} dot />
                </DetailRow>
                <DetailRow label="订阅 ID" value={detailData.subscription.subscriptionId} mono />
                <DetailRow label="用户 ID" value={detailData.subscription.userId} mono />
                <DetailRow
                  label="验证时间"
                  value={detailData.subscription.verifiedAt
                    ? new Date(detailData.subscription.verifiedAt).toLocaleString('zh-CN', { hour12: false })
                    : '未验证'}
                  mono
                />
                <DetailRow
                  label="订阅时间"
                  value={detailData.subscription.subscribeTime
                    ? new Date(detailData.subscription.subscribeTime).toLocaleString('zh-CN', { hour12: false })
                    : '—'}
                  mono
                />
                <DetailRow
                  label="退订时间"
                  value={detailData.subscription.unsubscribeTime
                    ? new Date(detailData.subscription.unsubscribeTime).toLocaleString('zh-CN', { hour12: false })
                    : '—'}
                  mono
                />
              </DetailCard>
              <ActionRow style={styles.sheetActionsWrap}>
                {canUpdate && detailData.subscription.status === 2 && Boolean(detailData.subscription.verifiedAt) && (
                  <ActionButton
                    variant="success"
                    label="设为已订阅"
                    disabled={batchBusy}
                    onPress={() => void executeBatchStatus([detailData.subscription.subscriptionId], 1)}
                    style={styles.sheetBtn}
                  />
                )}
                {canUpdate && detailData.subscription.status !== 2 && (
                  <ActionButton
                    label="设为已退订"
                    variant="warning"
                    disabled={batchBusy}
                    onPress={() => void executeBatchStatus([detailData.subscription.subscriptionId], 2)}
                    style={styles.sheetBtn}
                  />
                )}
                {canDelete && (
                  <ActionButton
                    label="删除"
                    variant="danger"
                    disabled={batchBusy}
                    onPress={() => setConfirmDeleteIds([detailData.subscription.subscriptionId])}
                    style={styles.sheetBtn}
                  />
                )}
              </ActionRow>
            </View>
          ) : null}
        </BottomSheet>
      )}

      {confirmDeleteIds && (
        <BottomSheet hideCloseButton title="删除邮件订阅" compact close={() => setConfirmDeleteIds(null)}>
          <View style={[styles.warnBox, { backgroundColor: colors.dangerSoft, borderColor: colors.dangerBorder }]}>
            <ThemedText type="small" themeColor="danger">
              确认删除选中的 {confirmDeleteIds.length} 条邮件订阅记录？删除后不可恢复。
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
