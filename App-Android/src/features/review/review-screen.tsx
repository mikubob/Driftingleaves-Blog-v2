import { Image } from 'expo-image';
import { Redirect, router, useFocusEffect, useLocalSearchParams } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useEffectEvent, useRef, useState, type ReactNode, type RefObject } from 'react';
import { StyleSheet, TextInput, View } from 'react-native';
import ReanimatedSwipeable, { type SwipeableMethods } from 'react-native-gesture-handler/ReanimatedSwipeable';

import {
  batchDeleteDiscussion,
  batchSubmitReview,
  prepareReviewBatchItems,
  readAdminComments,
  readAdminMessages,
  readReviewPage,
  reviewNodeId,
  type AdminDiscussionPage,
  type ReviewItem,
  type ReviewNode,
  type ReviewPage,
} from '@/api/review';
import { AdminBadge, type BadgeTone } from '@/components/admin-badge';
import { AdminScreen } from '@/components/admin-screen';
import { BottomSheet } from '@/components/bottom-sheet';
import { FilterDrawer, FilterOptionGroup } from '@/components/filter-drawer';
import { DateTimeRangeFields } from '@/components/date-time-range-fields';
import { dateTimeRangeError } from '@/lib/date-time-range';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ResourceEmptyCard, ResourceErrorCard, ResourceListSkeleton, type ResourcePageError } from '@/components/resource-state-view';
import { SegmentedControl } from '@/components/segmented-control';
import { SelectionBar, SelectionCheckbox, selectionCardStyle, type SelectionAction } from '@/components/selection-bar';
import { ReviewAuthorBadges } from '@/features/review/review-author-badges';
import { ThemedText } from '@/components/themed-text';
import { ToolbarButton } from '@/components/toolbar-button';
import { ToastPill, type ToastTone } from '@/components/toast-pill';
import { reviewQueues } from '@/constants/review-queues';
import { DASHBOARD_HREF } from '@/constants/routes';
import { cardShadow, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { isSessionEnded, SessionError, sessionErrorText } from '@/lib/api-client';
import { hapticLight, hapticMedium, hapticNotification } from '@/lib/haptics';
import { canBrowseReview, hasAllScope, hasPermission, useSession } from '@/session/session';

/** 审核入口页：按路由参数与权限解析当前评论/留言队列，无权访问时回退到工作台。 */
export default function ReviewScreen() {
  const { queue } = useLocalSearchParams<{ queue?: string }>();
  const { state } = useSession();
  if (state.phase !== 'ready') return null;
  const queues = reviewQueues.filter((item) => canBrowseReview(state.account, item.queue));
  const current = queue === undefined ? queues[0] : queues.find((item) => item.queue === queue);

  if (!current) {
    return <Redirect href={DASHBOARD_HREF} />;
  }

  const canReview =
    current.queue === 'comments'
      ? hasPermission(state.account, 'blog:comment:review')
      : hasAllScope(state.account, 'blog:message:review');
  const canModerate =
    current.queue === 'comments'
      ? hasPermission(state.account, 'blog:comment:moderate')
      : hasAllScope(state.account, 'blog:message:moderate');

  return (
    <QueueScreen
      key={`${state.account.generation}:${current.queue}`}
      current={current}
      queues={queues}
      generation={state.account.generation}
      canReview={canReview}
      canModerate={canModerate}
    />
  );
}

type Queue = (typeof reviewQueues)[number];
type ListMode = 'pending' | 'all';
type LoadedPending = ReviewPage & { records: ReviewItem[] };
type LoadedAll = AdminDiscussionPage & { records: ReviewNode[] };

const statusLabels: Record<number, string> = { 0: '待审', 1: '已通过', 2: '已驳回' };
const statusTones: Record<number, BadgeTone> = { 0: 'pending', 1: 'success', 2: 'danger' };

/** 审核队列主体：支持待审队列与全部列表切换、条件筛选、多选批量审核及删除分支。 */
function QueueScreen({
  current,
  queues,
  generation,
  canReview,
  canModerate,
}: {
  current: Queue;
  queues: Queue[];
  generation: string;
  canReview: boolean;
  canModerate: boolean;
}) {
  const colors = useTheme();
  const { restore, reviewChanges, reviewChanged, summary } = useSession();
  const change = reviewChanges[current.queue];

  const [mode, setMode] = useState<ListMode>('pending');
  const [loadedPending, setLoadedPending] = useState<LoadedPending>();
  const [loadedAll, setLoadedAll] = useState<LoadedAll>();
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<ResourcePageError>();

  // 全部列表筛选条件
  const [statusFilter, setStatusFilter] = useState<0 | 1 | 2 | null>(null);
  const [secretFilter, setSecretFilter] = useState<0 | 1 | null>(null);
  const [rootOnly, setRootOnly] = useState(false);
  const [articleIdFilter, setArticleIdFilter] = useState('');
  const [userIdFilter, setUserIdFilter] = useState('');
  const [messageTime, setMessageTime] = useState({ begin: '', end: '' });
  const [filterOpen, setFilterOpen] = useState(false);
  const [advancedFilters, setAdvancedFilters] = useState(false);

  const [draftStatus, setDraftStatus] = useState<0 | 1 | 2 | null>(null);
  const [draftSecret, setDraftSecret] = useState<0 | 1 | null>(null);
  const [draftRootOnly, setDraftRootOnly] = useState(false);
  const [draftArticleId, setDraftArticleId] = useState('');
  const [draftUserId, setDraftUserId] = useState('');
  const [draftTime, setDraftTime] = useState(messageTime);

  // 多选与批量动作
  const [selecting, setSelecting] = useState(false);
  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const [batchBusy, setBatchBusy] = useState(false);
  const [confirmBatch, setConfirmBatch] = useState<'reject' | 'delete' | null>(null);

  const [confirmQuickRejectId, setConfirmQuickRejectId] = useState<string | null>(null);
  const [filterError, setFilterError] = useState('');
  const [notice, setNotice] = useState<{ text: string; tone: ToastTone }>();

  const requests = useRef({ attempt: 0, inFlight: false });
  const openSwipeRef = useRef<SwipeableMethods | null>(null);

  useFocusEffect(
    useCallback(() => {
      // 离开页面时结束多选，切回来从普通列表开始。
      return () => {
        setSelecting(false);
        setSelectedIds([]);
        setConfirmBatch(null);
      };
    }, []),
  );

  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(() => setNotice(undefined), 3800);
    return () => clearTimeout(timer);
  }, [notice]);

  const canAnyBatch = mode === 'all' && (canReview || canModerate);
  const activeSelecting = canAnyBatch && selecting;

  /** 按当前列表模式分页拉取待审队列或全部记录，并按 ID 去重合并分页结果。 */
  async function load(page: number, pullRefresh = false) {
    // 1. 校验并占用请求锁，记录本次请求代次以丢弃过期响应。
    const request = requests.current;
    if (request.inFlight) return;
    request.inFlight = true;
    const attempt = ++request.attempt;
    setLoading(true);
    if (pullRefresh) setRefreshing(true);
    setError(undefined);
    let requestPage = page;
    try {
      // 2. 按待审队列或全部列表分支拉取数据并去重合并。
      if (mode === 'pending') {
        let data = await readReviewPage(generation, current.queue, page);
        const scopeChanged =
          loadedPending && (loadedPending.scope !== data.scope || loadedPending.canReview !== data.canReview);
        if (attempt !== request.attempt) return;
        if (scopeChanged && page > 1) {
          setLoadedPending(undefined);
          requestPage = 1;
          data = await readReviewPage(generation, current.queue, requestPage);
        }
        if (attempt !== request.attempt) return;
        const records = new Map<string, ReviewItem>();
        if (data.items.page > 1) {
          loadedPending?.records.forEach((item) => records.set(item.id, item));
        }
        data.items.records.forEach((item) => records.set(item.id, item));
        setLoadedPending({ ...data, records: [...records.values()] });
      } else {
        const data =
          current.queue === 'comments'
            ? await readAdminComments(generation, {
                page,
                pageSize: 20,
                status: statusFilter,
                articleId: articleIdFilter || undefined,
                userId: userIdFilter || undefined,
                parentId: rootOnly ? '0' : undefined,
              })
            : await readAdminMessages(generation, {
                page,
                pageSize: 20,
                status: statusFilter,
                isSecret: secretFilter,
                userId: userIdFilter || undefined,
                parentId: rootOnly ? '0' : undefined,
                ...messageTime,
              });
        if (attempt !== request.attempt) return;
        const records = new Map<string, ReviewNode>();
        if (data.page > 1) {
          loadedAll?.records.forEach((item) => {
            const nid = reviewNodeId(item);
            if (nid) records.set(nid, item);
          });
        }
        data.records.forEach((item) => {
          const nid = reviewNodeId(item);
          if (nid) records.set(nid, item);
        });
        setLoadedAll({ ...data, records: [...records.values()] });
        if (data.page === 1) {
          setSelectedIds((currentIds) => currentIds.length ? currentIds.filter((id) => records.has(id)) : currentIds);
        }
      }
    } catch (failure) {
      // 3. 处理权限变化与会话失效，否则展示分页错误提示。
      if (attempt !== request.attempt) return;
      if (failure instanceof SessionError) {
        if (failure.code === 'FORBIDDEN') {
          setLoadedPending(undefined);
          setLoadedAll(undefined);
          setSelectedIds([]);
          requestPage = 1;
        }
        if (isSessionEnded(failure)) {
          await restore();
          return;
        }
      }
      setError({
        message: sessionErrorText(failure, requestPage === 1 ? '列表加载失败' : '下一页加载失败'),
        page: requestPage,
        pullRefresh,
      });
    } finally {
      if (attempt === request.attempt) {
        request.inFlight = false;
        setLoading(false);
        setRefreshing(false);
      }
    }
  }

  const loadFirstPage = useEffectEvent(() => void load(1));
  useEffect(() => {
    const request = requests.current;
    const timer = setTimeout(() => loadFirstPage(), 0);
    return () => {
      clearTimeout(timer);
      request.attempt++;
      request.inFlight = false;
    };
  }, [change, mode, statusFilter, secretFilter, rootOnly, articleIdFilter, userIdFilter, messageTime]);

  /** 打开筛选抽屉并同步当前已生效的筛选条件到草稿状态。 */
  function openFilterDrawer() {
    setDraftStatus(statusFilter);
    setDraftSecret(secretFilter);
    setDraftRootOnly(rootOnly);
    setDraftArticleId(articleIdFilter);
    setDraftUserId(userIdFilter);
    setAdvancedFilters(!!userIdFilter || (current.queue === 'comments' && !!articleIdFilter));
    setDraftTime(messageTime);
    setFilterError('');
    setFilterOpen(true);
  }

  /** 应用抽屉中的筛选条件并清空旧的全量列表与多选状态。 */
  function applyFilter() {
    const articleId = draftArticleId.trim();
    const userId = draftUserId.trim();
    if (articleId && !/^[1-9]\d{0,18}$/.test(articleId)) {
      setAdvancedFilters(true);
      setFilterError('文章 ID 必须为正整数');
      return;
    }
    if (userId && !/^[1-9]\d{0,18}$/.test(userId)) {
      setAdvancedFilters(true);
      setFilterError('用户 ID 必须为正整数');
      return;
    }
    const rangeError = dateTimeRangeError(draftTime);
    if (rangeError) {
      setFilterError(rangeError);
      return;
    }
    setFilterError('');
    setFilterOpen(false);
    if (
      draftStatus === statusFilter && draftSecret === secretFilter && draftRootOnly === rootOnly &&
      articleId === articleIdFilter && userId === userIdFilter &&
      draftTime.begin === messageTime.begin && draftTime.end === messageTime.end
    ) return;
    setLoadedAll(undefined);
    setSelectedIds([]);
    setStatusFilter(draftStatus);
    setSecretFilter(draftSecret);
    setRootOnly(draftRootOnly);
    setArticleIdFilter(articleId);
    setUserIdFilter(userId);
    setMessageTime(draftTime);
  }

  /** 重置全部筛选条件并清空已加载的全量列表。 */
  function resetFilter() {
    setFilterError('');
    setFilterOpen(false);
    if (statusFilter === null && secretFilter === null && !rootOnly && !articleIdFilter && !userIdFilter &&
        !messageTime.begin && !messageTime.end) return;
    setLoadedAll(undefined);
    setSelectedIds([]);
    setStatusFilter(null);
    setSecretFilter(null);
    setRootOnly(false);
    setArticleIdFilter('');
    setUserIdFilter('');
    setMessageTime({ begin: '', end: '' });
  }

  /** 切换单条记录的多选状态。 */
  function toggleSelected(id: string) {
    setSelectedIds((currentIds) =>
      currentIds.includes(id) ? currentIds.filter((item) => item !== id) : [...currentIds, id],
    );
  }

  const allNodes = loadedAll?.records ?? [];
  const allVisibleSelected =
    allNodes.length > 0 &&
    allNodes.every((item) => {
      const nid = reviewNodeId(item);
      return nid ? selectedIds.includes(nid) : true;
    });

  /** 全选或取消全选当前已加载的记录。 */
  function toggleSelectAll() {
    if (allVisibleSelected) {
      setSelectedIds([]);
    } else {
      setSelectedIds(allNodes.map((item) => reviewNodeId(item)).filter((id): id is string => !!id));
    }
  }

  /** 左滑快捷审核单条记录：拉取最新版本并提交通过或驳回。 */
  async function executeQuickReview(id: string, targetStatus: 1 | 2) {
    if (batchBusy) return;
    setConfirmQuickRejectId(null);
    openSwipeRef.current?.close();
    openSwipeRef.current = null;
    const attempt = requests.current.attempt;
    setBatchBusy(true);
    try {
      const items = await prepareReviewBatchItems(
        generation,
        current.queue,
        [id],
        () => attempt !== requests.current.attempt,
      );
      await batchSubmitReview(generation, current.queue, items, targetStatus);
      hapticNotification(targetStatus === 1 ? 'success' : 'warning');
      setNotice({
        text: targetStatus === 1 ? '已通过该记录' : '已驳回该记录',
        tone: targetStatus === 1 ? 'success' : 'warning',
      });
      reviewChanged(current.queue);
      await load(1, true);
    } catch (failure) {
      if (failure instanceof SessionError && failure.code === 'ABORTED') return;
      if (isSessionEnded(failure)) {
        await restore();
      } else {
        hapticNotification('error');
        setNotice({ text: sessionErrorText(failure, '审核失败，请刷新核对最新状态'), tone: 'error' });
      }
    } finally {
      setBatchBusy(false);
    }
  }

  /** 批量通过或驳回选中记录，提交前先拉取最新版本并刷新待审计数。 */
  async function executeBatchReview(targetStatus: 1 | 2) {
    if (selectedIds.length === 0) return;
    setConfirmBatch(null);
    const attempt = requests.current.attempt;
    setBatchBusy(true);
    try {
      // 1. 拉取选中记录最新版本并提交批量审核结果。
      const items = await prepareReviewBatchItems(
        generation,
        current.queue,
        selectedIds,
        () => attempt !== requests.current.attempt,
      );
      await batchSubmitReview(generation, current.queue, items, targetStatus);
      // 2. 清理多选状态，通知待审摘要变更并刷新列表首页。
      hapticNotification(targetStatus === 1 ? 'success' : 'warning');
      setNotice({
        text: targetStatus === 1 ? `已通过 ${selectedIds.length} 条记录` : `已驳回 ${selectedIds.length} 条记录`,
        tone: targetStatus === 1 ? 'success' : 'warning',
      });
      setSelectedIds([]);
      setSelecting(false);
      reviewChanged(current.queue);
      await load(1, true);
    } catch (failure) {
      if (failure instanceof SessionError && failure.code === 'ABORTED') return;
      if (isSessionEnded(failure)) {
        await restore();
      } else {
        hapticNotification('error');
        setNotice({ text: sessionErrorText(failure, '批量审核失败，请刷新核对最新状态'), tone: 'error' });
      }
    } finally {
      setBatchBusy(false);
    }
  }

  /** 批量删除选中的讨论分支及其下全部子回复。 */
  async function executeBatchDelete() {
    if (selectedIds.length === 0) return;
    setConfirmBatch(null);
    setBatchBusy(true);
    try {
      await batchDeleteDiscussion(generation, current.queue, selectedIds);
      hapticNotification('warning');
      setNotice({ text: `已删除 ${selectedIds.length} 个分支及其下所有回复`, tone: 'warning' });
      setSelectedIds([]);
      setSelecting(false);
      reviewChanged(current.queue);
      await load(1, true);
    } catch (failure) {
      if (isSessionEnded(failure)) {
        await restore();
      } else {
        hapticNotification('error');
        setNotice({ text: sessionErrorText(failure, '批量删除分支失败'), tone: 'error' });
      }
    } finally {
      setBatchBusy(false);
    }
  }

  const selectionActions: SelectionAction[] = [
    ...(canReview
      ? [
          {
            key: 'approve',
            label: '通过',
            variant: 'success' as const,
            onPress: () => void executeBatchReview(1),
          },
          {
            key: 'reject',
            label: '驳回',
            variant: 'warning' as const,
            onPress: () => setConfirmBatch('reject'),
          },
        ]
      : []),
    ...(canModerate
      ? [
          {
            key: 'delete',
            label: '删除分支',
            variant: 'danger' as const,
            onPress: () => setConfirmBatch('delete'),
          },
        ]
      : []),
  ];

  const activeFilterCount =
    (statusFilter !== null ? 1 : 0) +
    (current.queue === 'messages' && secretFilter !== null ? 1 : 0) +
    (rootOnly ? 1 : 0) +
    (current.queue === 'comments' && articleIdFilter ? 1 : 0) +
    (userIdFilter ? 1 : 0) +
    (current.queue === 'messages' ? Number(!!messageTime.begin) + Number(!!messageTime.end) : 0);

  const nextPage =
    mode === 'pending' ? (loadedPending?.items.page ?? 0) + 1 : (loadedAll?.page ?? 0) + 1;
  const hasNext =
    mode === 'pending'
      ? !!loadedPending && nextPage <= Number(loadedPending.items.totalPages) && nextPage <= 100000
      : !!loadedAll && nextPage <= Number(loadedAll.totalPages) && nextPage <= 100000;

  const summaryCounts: Record<Queue['queue'], string | undefined> = {
    comments: summary?.pendingCommentCount,
    messages: summary?.pendingMessageCount,
  };

  const batchToggle = canAnyBatch && (
    <ToolbarButton
      icon={selecting ? 'close' : 'select'}
      label={selecting ? '退出多选' : '多选'}
      active={selecting}
      onPress={() => {
        setSelecting((currentFlag) => !currentFlag);
        setSelectedIds([]);
      }}
    />
  );
  const filterButton = mode === 'all' && (
    <ToolbarButton icon="filter" label="筛选条件" count={activeFilterCount} onPress={openFilterDrawer} />
  );

  return (
    <>
    <AdminScreen
      title="审核"
      accessory={
        <View style={styles.headerActions}>
          {batchToggle}
          {mode === 'pending' && loadedPending && (
            <AdminBadge
              label={(loadedPending.scope === 'SELF' ? '我的文章' : '全部') + (loadedPending.canReview ? '' : ' · 只读')}
              pill
            />
          )}
        </View>
      }
      floatingAccessory={
        <View style={styles.headerActions}>
          {batchToggle}
          {filterButton}
        </View>
      }
      refreshing={refreshing}
      onRefresh={() => void load(1, true)}>
      <SegmentedControl
        value={current.queue}
        onChange={(nextQueue) => router.setParams({ queue: nextQueue })}
        options={queues.map((item) => ({
          value: item.queue,
          label: item.label,
          accessibilityLabel: item.label,
          count:
            item.queue === current.queue && loadedPending
              ? loadedPending.items.total
              : summaryCounts[item.queue],
        }))}
      />

      <View style={styles.modeRow}>
        <View style={styles.modeSwitchWrap}>
          <SegmentedControl
            value={mode}
            onChange={(nextMode) => {
              setMode(nextMode);
              setSelecting(false);
              setSelectedIds([]);
              setError(undefined);
            }}
            options={[
              { value: 'pending', label: '待审队列', accessibilityLabel: '待审队列' },
              { value: 'all', label: '全部列表', accessibilityLabel: '全部列表' },
            ]}
          />
        </View>
        {filterButton}
      </View>

      {activeSelecting && (
        <SelectionBar
          selectedCount={selectedIds.length}
          allVisibleSelected={allVisibleSelected}
          busy={batchBusy}
          onToggleSelectAll={toggleSelectAll}
          onClear={() => setSelectedIds([])}
          onExit={() => {
            setSelecting(false);
            setSelectedIds([]);
          }}
          actions={selectionActions}
        />
      )}

      {loading && ((mode === 'pending' && !loadedPending) || (mode === 'all' && !loadedAll)) && (
        <ResourceListSkeleton label="正在加载" />
      )}

      {mode === 'pending' && loadedPending && (
        <View style={styles.listStack}>
          <View style={styles.sectionHeader}>
            <View style={styles.sectionTitleGroup}>
              <ThemedText accessibilityRole="header" type="smallBold" themeColor="textSecondary">
                {current.title}
              </ThemedText>
              <AdminBadge label="待审" tone="pending" dot pill />
            </View>
            <ThemedText type="caption" themeColor="textMuted" style={styles.countCaption}>
              共 {loadedPending.items.total} 条
            </ThemedText>
          </View>
          {loadedPending.records.map((item) => (
            <SwipeReviewRow
              key={item.id}
              enabled={canReview && loadedPending.canReview && !batchBusy}
              showApprove
              showReject
              openSwipeRef={openSwipeRef}
              onApprove={() => void executeQuickReview(item.id, 1)}
              onReject={() => setConfirmQuickRejectId(item.id)}>
              <ReviewCard item={item} queue={current.queue} />
            </SwipeReviewRow>
          ))}
          {loadedPending.records.length === 0 && (
            <ResourceEmptyCard
              icon={{ ios: 'checkmark.circle', android: 'check_circle' }}
              title={`暂无${current.title}`}
            />
          )}
        </View>
      )}

      {mode === 'all' && loadedAll && (
        <View style={styles.listStack}>
          <View style={styles.sectionHeader}>
            <ThemedText accessibilityRole="header" type="smallBold" themeColor="textSecondary">
              全部{current.queue === 'comments' ? '评论' : '留言'}
            </ThemedText>
            <ThemedText type="caption" themeColor="textMuted" style={styles.countCaption}>
              共 {loadedAll.total} 条
            </ThemedText>
          </View>
          {loadedAll.records.map((node) => {
            const nid = reviewNodeId(node) ?? '';
            const checked = selectedIds.includes(nid);
            return (
              <SwipeReviewRow
                key={nid}
                enabled={!selecting && canReview && !batchBusy && !!nid}
                showApprove={node.status !== 1}
                showReject={node.status !== 2}
                openSwipeRef={openSwipeRef}
                onApprove={() => void executeQuickReview(nid, 1)}
                onReject={() => setConfirmQuickRejectId(nid)}>
                <AdminDiscussionCard
                  node={node}
                  queue={current.queue}
                  selecting={selecting}
                  checked={checked}
                  onPress={() => {
                    if (selecting) {
                      toggleSelected(nid);
                    } else if (nid) {
                      router.push({ pathname: '/review-detail', params: { queue: current.queue, id: nid } });
                    }
                  }}
                  onLongPress={() => {
                    if (!canAnyBatch || !nid) return;
                    setSelecting(true);
                    setSelectedIds((currentIds) => (currentIds.includes(nid) ? currentIds : [...currentIds, nid]));
                  }}
                />
              </SwipeReviewRow>
            );
          })}
          {loadedAll.records.length === 0 && (
            <ResourceEmptyCard
              icon={{ ios: 'tray', android: 'inbox' }}
              title={`没有匹配的${current.queue === 'comments' ? '评论' : '留言'}`}
            />
          )}
        </View>
      )}

      {error && (
        <ResourceErrorCard
          message={error.message}
          onRetry={() => void load(error.page, error.pullRefresh)}
        />
      )}

      {!error && hasNext && (
        <ActionButton
          label="加载更多"
          variant="secondary"
          loading={loading}
          disabled={loading}
          onPress={() => void load(nextPage)}
        />
      )}

      {filterOpen && (
        <FilterDrawer
          title={`筛选${current.queue === 'comments' ? '评论' : '留言'}`}
          error={filterError}
          close={() => setFilterOpen(false)}
          onReset={resetFilter}
          onApply={applyFilter}>
          <FilterOptionGroup
            label="审核状态"
            value={draftStatus}
            onChange={setDraftStatus}
            options={[
              { label: '全部', value: null },
              { label: '待审', value: 0 },
              { label: '已通过', value: 1 },
              { label: '已驳回', value: 2 },
            ]}
          />
          {current.queue === 'messages' && (
            <FilterOptionGroup
              label="隐私类型"
              value={draftSecret}
              onChange={setDraftSecret}
              options={[
                { label: '全部', value: null },
                { label: '公开留言', value: 0 },
                { label: '私密留言', value: 1 },
              ]}
            />
          )}
          <FilterOptionGroup
            label="层级范围"
            value={draftRootOnly}
            onChange={setDraftRootOnly}
            options={[
              { label: '全部层级', value: false },
              { label: '仅看主贴', value: true },
            ]}
          />
          {current.queue === 'messages' && (
            <DateTimeRangeFields {...draftTime} onChange={(key, value) => {
              setDraftTime((current) => ({ ...current, [key]: value }));
              setFilterError('');
            }} />
          )}
          <PressableScale
            accessibilityRole="button"
            accessibilityState={{ expanded: advancedFilters }}
            onPress={() => setAdvancedFilters((current) => !current)}
            style={[styles.advancedToggle, { backgroundColor: colors.surface, borderColor: colors.border }]}>
            <ThemedText type="smallBold">高级筛选</ThemedText>
            <SymbolView
              name={advancedFilters ? { ios: 'chevron.up', android: 'expand_less' } : { ios: 'chevron.down', android: 'expand_more' }}
              size={16}
              tintColor={colors.textMuted}
              accessible={false}
            />
          </PressableScale>
          {advancedFilters && (
            <View style={styles.advancedFields}>
              {current.queue === 'comments' && (
                <View style={styles.fieldGroup}>
                  <ThemedText type="smallBold" themeColor="textSecondary">
                    文章 ID（可选）
                  </ThemedText>
                  <TextInput
                    accessibilityLabel="文章 ID"
                    placeholder="输入十进制文章 ID"
                    placeholderTextColor={colors.textMuted}
                    keyboardType="number-pad"
                    value={draftArticleId}
                    onChangeText={setDraftArticleId}
                    style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
                  />
                </View>
              )}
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
            </View>
          )}
        </FilterDrawer>
      )}

      {confirmBatch && (
        <BottomSheet
          title={confirmBatch === 'reject' ? '批量驳回确认' : '批量删除分支'}
          compact
          close={() => setConfirmBatch(null)}>
          <View
            style={[
              styles.warnBox,
              { backgroundColor: colors.commentSoft, borderColor: colors.commentBorder },
            ]}>
            <ThemedText type="small" themeColor="danger">
              {confirmBatch === 'reject'
                ? `确认驳回选中的 ${selectedIds.length} 条记录？若包含父节点，其下所有回复都会从公开页面隐藏，子回复原有审核状态保留。`
                : `确认删除选中的 ${selectedIds.length} 个分支？每个节点及其下所有子回复都会被永久删除且不可恢复。`}
            </ThemedText>
          </View>
          <View style={styles.sheetActions}>
            <ActionButton
              label="取消"
              variant="secondary"
              onPress={() => setConfirmBatch(null)}
              style={styles.sheetBtn}
            />
            <ActionButton
              label={confirmBatch === 'reject' ? '确认驳回' : '确认删除分支'}
              variant={confirmBatch === 'reject' ? 'warning' : 'danger'}
              onPress={() => (confirmBatch === 'reject' ? void executeBatchReview(2) : void executeBatchDelete())}
              style={styles.sheetBtn}
            />
          </View>
        </BottomSheet>
      )}

      {confirmQuickRejectId && (
        <BottomSheet title="驳回确认" compact close={() => setConfirmQuickRejectId(null)}>
          <View style={[styles.warnBox, { backgroundColor: colors.commentSoft, borderColor: colors.commentBorder }]}>
            <ThemedText type="small" themeColor="danger">
              确认驳回该记录？若包含子回复，其下所有回复都会从公开页面隐藏，子回复原有审核状态保留。
            </ThemedText>
          </View>
          <View style={styles.sheetActions}>
            <ActionButton
              label="取消"
              variant="secondary"
              onPress={() => setConfirmQuickRejectId(null)}
              style={styles.sheetBtn}
            />
            <ActionButton
              label="确认驳回"
              variant="warning"
              onPress={() => void executeQuickReview(confirmQuickRejectId, 2)}
              style={styles.sheetBtn}
            />
          </View>
        </BottomSheet>
      )}

    </AdminScreen>
    <ToastPill message={notice?.text} tone={notice?.tone} />
    </>
  );
}

/** 苹果邮件风格左滑快捷审核容器：支持单条快速通过与带确认的驳回，展开新行时自动收起旧行。 */
function SwipeReviewRow({
  enabled,
  showApprove,
  showReject,
  openSwipeRef,
  onApprove,
  onReject,
  children,
}: {
  enabled: boolean;
  showApprove: boolean;
  showReject: boolean;
  openSwipeRef: RefObject<SwipeableMethods | null>;
  onApprove: () => void;
  onReject: () => void;
  children: ReactNode;
}) {
  const colors = useTheme();
  const swipeRef = useRef<SwipeableMethods>(null);

  if (!enabled || (!showApprove && !showReject)) {
    return <>{children}</>;
  }

  return (
    <ReanimatedSwipeable
      ref={swipeRef}
      friction={2}
      rightThreshold={40}
      overshootRight={false}
      onSwipeableWillOpen={() => {
        hapticLight();
        if (openSwipeRef.current && openSwipeRef.current !== swipeRef.current) {
          openSwipeRef.current.close();
        }
        openSwipeRef.current = swipeRef.current;
      }}
      onSwipeableClose={() => {
        if (openSwipeRef.current === swipeRef.current) {
          openSwipeRef.current = null;
        }
      }}
      renderRightActions={() => (
        <View style={styles.swipeActions}>
          {showApprove && (
            <PressableScale
              accessibilityRole="button"
              accessibilityLabel="快捷通过"
              onPress={() => {
                swipeRef.current?.close();
                hapticLight();
                onApprove();
              }}
              style={[
                styles.swipeActionBtn,
                { backgroundColor: colors.successSoft, borderColor: colors.successBorder },
              ]}>
              <SymbolView
                name={{ ios: 'checkmark', android: 'check' }}
                size={18}
                tintColor={colors.success}
                accessible={false}
              />
              <ThemedText type="caption" themeColor="success" style={styles.swipeActionText}>
                通过
              </ThemedText>
            </PressableScale>
          )}
          {showReject && (
            <PressableScale
              accessibilityRole="button"
              accessibilityLabel="快捷驳回"
              onPress={() => {
                swipeRef.current?.close();
                hapticMedium();
                onReject();
              }}
              style={[
                styles.swipeActionBtn,
                { backgroundColor: colors.commentSoft, borderColor: colors.commentBorder },
              ]}>
              <SymbolView
                name={{ ios: 'xmark', android: 'close' }}
                size={18}
                tintColor={colors.comment}
                accessible={false}
              />
              <ThemedText type="caption" themeColor="comment" style={styles.swipeActionText}>
                驳回
              </ThemedText>
            </PressableScale>
          )}
        </View>
      )}>
      {children}
    </ReanimatedSwipeable>
  );
}

/** 待审队列单条记录卡片：展示作者、时间、待审徽标及内容预览（私密留言默认折叠）。 */
function ReviewCard({ item, queue }: { item: ReviewItem; queue: Queue['queue'] }) {
  const colors = useTheme();
  const isDark = colors.isDark;
  const nickname = item.nickname || '站点用户';
  const avatarTint = queue === 'comments' ? colors.comment : colors.message;
  const avatarBg = queue === 'comments' ? colors.commentSoft : colors.messageSoft;

  return (
    <PressableScale
      accessibilityRole="button"
      onPress={() => router.push({ pathname: '/review-detail', params: { queue, id: item.id } })}
      style={[
        styles.card,
        { backgroundColor: colors.surface, borderColor: colors.hairline },
        cardShadow(isDark),
      ]}>
      <View style={styles.meta}>
        {item.avatar?.startsWith('https://') ? (
          <Image source={{ uri: item.avatar }} style={styles.avatarImage} contentFit="cover" />
        ) : (
          <View style={[styles.avatarFallback, { backgroundColor: avatarBg }]}>
            <ThemedText style={[styles.avatarLetter, { color: avatarTint }]}>
              {Array.from(nickname)[0]}
            </ThemedText>
          </View>
        )}
        <View style={styles.author}>
          <ThemedText type="smallBold" numberOfLines={1}>
            {nickname}
          </ThemedText>
          <ThemedText type="caption" themeColor="textMuted" numberOfLines={1}>
            {new Date(item.createTime).toLocaleString()}
          </ThemedText>
        </View>
        <AdminBadge label="待审" tone="pending" dot />
      </View>

      {item.secret ? (
        <View
          accessibilityLabel="🔒 私密留言"
          style={[
            styles.secretFold,
            { backgroundColor: colors.privateSoft, borderColor: colors.privateBorder },
          ]}>
          <ThemedText type="smallBold" themeColor="privateText" style={styles.secretText}>
            🔒 私密留言
          </ThemedText>
          <SymbolView
            name={{ ios: 'chevron.right', android: 'chevron_right' }}
            size={15}
            tintColor={colors.privateText}
            accessible={false}
          />
        </View>
      ) : (
        <View style={styles.preview}>
          <ThemedText numberOfLines={3} style={styles.previewText}>
            {item.preview}
          </ThemedText>
          <SymbolView
            name={{ ios: 'chevron.right', android: 'chevron_right' }}
            size={16}
            tintColor={colors.textMuted}
            accessible={false}
          />
        </View>
      )}
    </PressableScale>
  );
}

/** 全部列表单条记录卡片：支持多选勾选、审核状态展示及私密留言折叠。 */
function AdminDiscussionCard({
  node,
  queue,
  selecting,
  checked,
  onPress,
  onLongPress,
}: {
  node: ReviewNode;
  queue: Queue['queue'];
  selecting: boolean;
  checked: boolean;
  onPress: () => void;
  onLongPress: () => void;
}) {
  const colors = useTheme();
  const isDark = colors.isDark;
  const nickname = node.author?.nickname || '站点用户';
  const isSecret = queue === 'messages' && node.isSecret === 1;
  const statusText = statusLabels[node.status] ?? '待审';
  const statusTone = statusTones[node.status] ?? 'neutral';

  return (
    <PressableScale
      accessibilityRole="button"
      accessibilityState={selecting ? { selected: checked } : undefined}
      onPress={onPress}
      onLongPress={onLongPress}
      style={[
        styles.card,
        selectionCardStyle(colors, checked),
        cardShadow(isDark),
      ]}>
      <View style={styles.meta}>
        {selecting && <SelectionCheckbox selected={checked} />}
        <View style={styles.author}>
          <ThemedText type="smallBold" numberOfLines={1}>
            {nickname}
          </ThemedText>
          <ThemedText type="caption" themeColor="textMuted" numberOfLines={1}>
            {new Date(node.createTime).toLocaleString()}
            {node.parentId && node.parentId !== '0' ? ' · 回复' : ' · 根节点'}
          </ThemedText>
        </View>
        <AdminBadge label={statusText} tone={statusTone} dot />
      </View>

      <ReviewAuthorBadges node={node} />
      {isSecret ? (
        <View
          accessibilityLabel="🔒 私密留言"
          style={[
            styles.secretFold,
            { backgroundColor: colors.privateSoft, borderColor: colors.privateBorder },
          ]}>
          <ThemedText type="smallBold" themeColor="privateText" style={styles.secretText}>
            🔒 私密留言（点击查看详情）
          </ThemedText>
          <SymbolView
            name={{ ios: 'chevron.right', android: 'chevron_right' }}
            size={15}
            tintColor={colors.privateText}
            accessible={false}
          />
        </View>
      ) : (
        <View style={styles.preview}>
          <ThemedText numberOfLines={3} style={styles.previewText}>
            {node.content}
          </ThemedText>
          <SymbolView
            name={{ ios: 'chevron.right', android: 'chevron_right' }}
            size={16}
            tintColor={colors.textMuted}
            accessible={false}
          />
        </View>
      )}
    </PressableScale>
  );
}

const styles = StyleSheet.create({
  headerActions: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  modeRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  modeSwitchWrap: {
    flex: 1,
  },
  listStack: {
    gap: 10,
  },
  sectionHeader: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 8,
    paddingHorizontal: 2,
  },
  sectionTitleGroup: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  countCaption: {
    fontVariant: ['tabular-nums'],
  },
  card: {
    borderRadius: Radii.card,
    borderWidth: 1,
    padding: 15,
    gap: 11,
  },
  meta: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
  },
  avatarImage: {
    width: 34,
    height: 34,
    borderRadius: 17,
  },
  avatarFallback: {
    width: 34,
    height: 34,
    borderRadius: 17,
    alignItems: 'center',
    justifyContent: 'center',
  },
  avatarLetter: {
    fontSize: 14,
    fontWeight: '700',
  },
  author: {
    flex: 1,
    minWidth: 0,
    gap: 1,
  },
  preview: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 10,
  },
  previewText: {
    flex: 1,
    fontSize: 14.5,
    lineHeight: 22,
  },
  secretFold: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
    paddingVertical: 10,
    paddingHorizontal: 12,
    borderRadius: Radii.control,
    borderWidth: 1,
  },
  secretText: {
    flex: 1,
    fontSize: 13,
  },
  advancedToggle: {
    minHeight: 48,
    paddingHorizontal: 12,
    paddingVertical: 8,
    borderWidth: StyleSheet.hairlineWidth,
    borderRadius: Radii.control,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 8,
  },
  advancedFields: {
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
    fontSize: 14,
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
  sheetBtn: {
    flex: 1,
  },
  swipeActions: {
    flexDirection: 'row',
    alignItems: 'stretch',
    gap: 8,
    paddingLeft: 8,
  },
  swipeActionBtn: {
    width: 68,
    minHeight: 48,
    borderRadius: Radii.card,
    borderWidth: 1,
    alignItems: 'center',
    justifyContent: 'center',
    gap: 4,
    paddingHorizontal: 8,
  },
  swipeActionText: {
    fontWeight: '600',
  },
});
