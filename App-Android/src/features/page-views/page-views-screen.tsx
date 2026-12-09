import { DateTimePicker } from '@expo/ui/community/datetime-picker';
import { router, useFocusEffect } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useRef, useState } from 'react';
import { Keyboard, StyleSheet, TextInput, useColorScheme, View } from 'react-native';

import { batchDeletePageViews, readPageViews, type PageViewItem } from '@/api/page-view';
import type { SiteCode } from '@/api/statistics';
import { AdminBadge } from '@/components/admin-badge';
import { AdminScreen } from '@/components/admin-screen';
import { BottomSheet } from '@/components/bottom-sheet';
import { DetailCard, DetailRow } from '@/components/detail-card';
import { FilterDrawer } from '@/components/filter-drawer';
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
import { isSessionEnded, sessionErrorText } from '@/lib/api-client';
import { canBrowsePageViews, hasAllScope, useSession } from '@/session/session';

const SITE_LABELS: Record<string, string> = { home: '主页', blog: '博客', cv: '简历' };

/** 将服务端时间字符串转换为本地时区展示文本，解析失败时原样返回。 */
function formatLocalTime(iso?: string | null) {
  if (!iso) return '—';
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return iso;
  return date.toLocaleString('zh-CN', { hour12: false });
}

/** 浏览记录管理页面，支持按站点及多维条件筛选、查看明细与批量清理。 */
export default function PageViewsScreen() {
  const colors = useTheme();
  const isDark = useColorScheme() === 'dark';
  const { state, restore } = useSession();
  const account = state.phase === 'ready' && canBrowsePageViews(state.account) ? state.account : undefined;
  const generation = account?.generation;

  const canDelete = !!account && hasAllScope(account, 'blog:view:delete');

  const [siteCode, setSiteCode] = useState<SiteCode>('');
  const [visitorIdFilter, setVisitorIdFilter] = useState('');
  const [userIdFilter, setUserIdFilter] = useState('');
  const [articleIdFilter, setArticleIdFilter] = useState('');
  const [pagePathFilter, setPagePathFilter] = useState('');
  const [refererFilter, setRefererFilter] = useState('');
  const [beginFilter, setBeginFilter] = useState('');
  const [endFilter, setEndFilter] = useState('');

  const [filterOpen, setFilterOpen] = useState(false);
  const [draftVisitorId, setDraftVisitorId] = useState('');
  const [draftUserId, setDraftUserId] = useState('');
  const [draftArticleId, setDraftArticleId] = useState('');
  const [draftPagePath, setDraftPagePath] = useState('');
  const [draftReferer, setDraftReferer] = useState('');
  const [draftBegin, setDraftBegin] = useState('');
  const [draftEnd, setDraftEnd] = useState('');
  const [filterError, setFilterError] = useState('');
  const [exactTime, setExactTime] = useState(false);
  const [timePicker, setTimePicker] = useState<{ field: 'begin' | 'end'; mode: 'date' | 'time'; value: Date } | null>(null);

  const [rows, setRows] = useState<PageViewItem[]>([]);
  const [total, setTotal] = useState('0');
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<ResourcePageError>();

  const [selecting, setSelecting] = useState(false);
  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);
  const [detailItem, setDetailItem] = useState<PageViewItem | null>(null);
  const [confirmDeleteIds, setConfirmDeleteIds] = useState<string[] | null>(null);
  const [notice, setNotice] = useState<{ text: string; tone: ToastTone }>();

  const requestNumber = useRef(0);
  const paging = useRef(false);

  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(() => setNotice(undefined), 3800);
    return () => clearTimeout(timer);
  }, [notice]);

  const activeSelecting = canDelete && selecting;
  const hasDrawerFilters = !!(
    visitorIdFilter ||
    userIdFilter ||
    articleIdFilter ||
    pagePathFilter ||
    refererFilter ||
    beginFilter ||
    endFilter
  );

  /** 按当前站点与抽屉筛选条件分页加载浏览记录，并丢弃过期响应。 */
  const load = useCallback(
    async (nextPage: number, pullRefresh = false) => {
      // 1. 校验会话与翻页锁，记录本次请求序号。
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

      // 2. 拉取浏览记录分页数据并写入列表状态。
      try {
        const result = await readPageViews(generation, {
          page: nextPage,
          pageSize: 20,
          siteCode,
          visitorId: visitorIdFilter || undefined,
          userId: userIdFilter || undefined,
          articleId: articleIdFilter || undefined,
          pagePath: pagePathFilter || undefined,
          referer: refererFilter || undefined,
          begin: beginFilter || undefined,
          end: endFilter || undefined,
        });
        if (attempt !== requestNumber.current) return;
        setRows((current) => (nextPage === 1 ? result.records : [...current, ...result.records]));
        if (nextPage === 1) {
          const loadedIds = new Set(result.records.map((row) => row.viewId));
          setSelectedIds((current) => current.length ? current.filter((id) => loadedIds.has(id)) : current);
        }
        setTotal(result.total);
        setPage(result.page);
        setTotalPages(Number(result.totalPages));
      } catch (failure) {
        if (attempt !== requestNumber.current) return;
        if (isSessionEnded(failure)) void restore();
        else setError({ message: sessionErrorText(failure, '浏览记录加载失败'), page: nextPage, pullRefresh });
      } finally {
        // 3. 释放翻页锁并结束加载状态。
        if (attempt === requestNumber.current) {
          paging.current = false;
          setLoading(false);
          setRefreshing(false);
        }
      }
    },
    [
      articleIdFilter,
      beginFilter,
      endFilter,
      generation,
      pagePathFilter,
      refererFilter,
      restore,
      siteCode,
      userIdFilter,
      visitorIdFilter,
    ],
  );

  useFocusEffect(
    useCallback(() => {
      void load(1);
      return () => {
        requestNumber.current += 1;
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

  /** 切换站点筛选分栏。 */
  function switchSite(next: SiteCode) {
    if (next === siteCode) return;
    resetPaging();
    setSiteCode(next);
  }

  /** 选定本地日期和时间后，按 UTC 时间筛选浏览记录。 */
  function openTimePicker(field: 'begin' | 'end') {
    const current = field === 'begin' ? draftBegin : draftEnd;
    const date = new Date(current);
    Keyboard.dismiss();
    setTimePicker({ field, mode: 'date', value: Number.isNaN(date.getTime()) ? new Date() : date });
  }

  /** 校验筛选条件，仅在已生效的条件改变时清空列表。 */
  function applyFilters() {
    const visitorId = draftVisitorId.trim();
    const userId = draftUserId.trim();
    const articleId = draftArticleId.trim();
    const pagePath = draftPagePath.trim();
    const referer = draftReferer.trim();
    const begin = draftBegin.trim();
    const end = draftEnd.trim();
    if ([visitorId, userId, articleId].some((id) => id && !/^[1-9]\d{0,18}$/.test(id))) {
      setFilterError('ID 必须为 1–19 位数字，且不能以 0 开头');
      return;
    }
    const invalidTime = [begin, end].some((value) => {
      if (!value) return false;
      const date = new Date(value);
      return !/^[1-9]\d{3}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/.test(value) ||
        Number.isNaN(date.getTime()) || date.toISOString() !== value;
    });
    if (invalidTime) {
      setExactTime(true);
      setFilterError('请填写 UTC 时间，精确到毫秒');
      return;
    }
    if (begin && end && begin >= end) {
      setFilterError('结束时间必须晚于开始时间');
      return;
    }
    setFilterError('');
    setFilterOpen(false);
    if (
      visitorId === visitorIdFilter && userId === userIdFilter && articleId === articleIdFilter &&
      pagePath === pagePathFilter && referer === refererFilter && begin === beginFilter && end === endFilter
    ) return;
    resetPaging();
    setVisitorIdFilter(visitorId);
    setUserIdFilter(userId);
    setArticleIdFilter(articleId);
    setPagePathFilter(pagePath);
    setRefererFilter(referer);
    setBeginFilter(begin);
    setEndFilter(end);
  }

  /** 切换单条浏览记录的选中状态。 */
  function toggleSelect(id: string) {
    setSelectedIds((prev) => (prev.includes(id) ? prev.filter((item) => item !== id) : [...prev, id]));
  }

  /** 批量清理选中的浏览明细并刷新列表。 */
  async function executeDelete(ids: string[]) {
    if (!generation || busy || ids.length === 0) return;
    setBusy(true);
    try {
      // 1. 提交批量清理请求。
      await batchDeletePageViews(generation, ids);

      // 2. 清理弹窗、选择态和关联详情，并重新加载第一页。
      setConfirmDeleteIds(null);
      setSelectedIds([]);
      setSelecting(false);
      if (detailItem && ids.includes(detailItem.viewId)) {
        setDetailItem(null);
      }
      setNotice({ text: `已清理 ${ids.length} 条浏览记录`, tone: 'success' });
      resetPaging();
      void load(1);
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setNotice({ text: sessionErrorText(failure, '清理浏览记录失败'), tone: 'error' });
    } finally {
      setBusy(false);
    }
  }

  if (!account) return null;

  const allVisibleSelected = rows.length > 0 && rows.every((row) => selectedIds.includes(row.viewId));
  const selectionActions: SelectionAction[] = canDelete
    ? [{ key: 'delete', label: '清理明细', variant: 'danger', onPress: () => setConfirmDeleteIds([...selectedIds]) }]
    : [];

  return (
    <>
      <AdminScreen
        title="浏览记录"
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
              active={hasDrawerFilters}
              onPress={() => {
                setDraftVisitorId(visitorIdFilter);
                setDraftUserId(userIdFilter);
                setDraftArticleId(articleIdFilter);
                setDraftPagePath(pagePathFilter);
                setDraftReferer(refererFilter);
                setDraftBegin(beginFilter);
                setDraftEnd(endFilter);
                setFilterOpen(true);
              }}
            />
            {canDelete ? (
              <ToolbarButton
                icon={activeSelecting ? 'close' : 'select'}
                label={activeSelecting ? '退出多选' : '多选清理'}
                active={activeSelecting}
                onPress={() => {
                  setSelecting((v) => !v);
                  setSelectedIds([]);
                }}
              />
            ) : null}
          </View>
        }
        refreshing={refreshing}
        onRefresh={() => {
          paging.current = false;
          void load(1, true);
        }}>
        <ThemedText type="small" themeColor="textSecondary">
          共 {total} 条明细
        </ThemedText>

        {activeSelecting ? (
          <SelectionBar
            selectedCount={selectedIds.length}
            allVisibleSelected={allVisibleSelected}
            busy={busy}
            actions={selectionActions}
            onToggleSelectAll={() =>
              setSelectedIds(allVisibleSelected ? [] : rows.map((row) => row.viewId))
            }
            onExit={() => {
              setSelecting(false);
              setSelectedIds([]);
            }}
          />
        ) : null}

      <SegmentedControl<SiteCode>
        value={siteCode}
        onChange={switchSite}
        options={[
          { value: '', label: '全部站点' },
          { value: 'home', label: '主页' },
          { value: 'blog', label: '博客' },
          { value: 'cv', label: '简历' },
        ]}
      />

      {loading && rows.length === 0 ? <ResourceListSkeleton count={4} /> : null}
      {!loading && error ? <ResourceErrorCard message={error.message} onRetry={() => void load(error.page, error.pullRefresh)} /> : null}
      {!loading && !error && rows.length === 0 ? (
        <ResourceEmptyCard icon={{ ios: 'eye', android: 'visibility' }} title="暂无浏览记录" />
      ) : null}

      {rows.length > 0 ? (
        <View style={styles.list}>
          {rows.map((item) => {
            const selected = selectedIds.includes(item.viewId);
            return (
              <PressableScale
                key={item.viewId}
                accessibilityRole="button"
                onPress={() => (activeSelecting ? toggleSelect(item.viewId) : setDetailItem(item))}
                onLongPress={() => {
                  if (!canDelete) return;
                  setSelecting(true);
                  toggleSelect(item.viewId);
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
                      {item.pageTitle || item.pagePath}
                    </ThemedText>
                    <ThemedText type="small" themeColor="textSecondary" numberOfLines={1}>
                      {item.pagePath}
                    </ThemedText>
                  </View>
                  <AdminBadge label={SITE_LABELS[item.siteCode] || item.siteCode} tone="neutral" pill />
                </View>
                <View style={styles.cardFooter}>
                  <ThemedText type="small" themeColor="textMuted" numberOfLines={1}>
                    {item.ipAddress || '未知 IP'} · {formatLocalTime(item.viewTime)}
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
          title="筛选浏览记录"
          error={filterError}
          close={() => {
            setTimePicker(null);
            setFilterError('');
            setFilterOpen(false);
          }}
          onReset={() => {
            setTimePicker(null);
            setFilterError('');
            setFilterOpen(false);
            if (hasDrawerFilters) {
              resetPaging();
              setVisitorIdFilter('');
              setUserIdFilter('');
              setArticleIdFilter('');
              setPagePathFilter('');
              setRefererFilter('');
              setBeginFilter('');
              setEndFilter('');
            }
          }}
          onApply={applyFilters}>
          <View style={styles.filterFields}>
            <View style={styles.field}>
              <ThemedText type="small" themeColor="textSecondary">
                访客 ID
              </ThemedText>
              <TextInput
                accessibilityLabel="访客 ID"
                value={draftVisitorId}
                onChangeText={setDraftVisitorId}
                keyboardType="number-pad"
                placeholder="十进制数字 ID"
                placeholderTextColor={colors.textMuted}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            <View style={styles.field}>
              <ThemedText type="small" themeColor="textSecondary">
                用户 ID
              </ThemedText>
              <TextInput
                accessibilityLabel="用户 ID"
                value={draftUserId}
                onChangeText={setDraftUserId}
                keyboardType="number-pad"
                placeholder="十进制数字 ID"
                placeholderTextColor={colors.textMuted}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            <View style={styles.field}>
              <ThemedText type="small" themeColor="textSecondary">
                文章 ID
              </ThemedText>
              <TextInput
                accessibilityLabel="文章 ID"
                value={draftArticleId}
                onChangeText={setDraftArticleId}
                keyboardType="number-pad"
                placeholder="十进制数字 ID"
                placeholderTextColor={colors.textMuted}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            <View style={styles.field}>
              <ThemedText type="small" themeColor="textSecondary">
                页面路径（精确）
              </ThemedText>
              <TextInput
                accessibilityLabel="页面路径"
                value={draftPagePath}
                onChangeText={setDraftPagePath}
                autoCapitalize="none"
                placeholder="例如：/articles/hello"
                placeholderTextColor={colors.textMuted}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            <View style={styles.field}>
              <ThemedText type="small" themeColor="textSecondary">
                来源地址
              </ThemedText>
              <TextInput
                accessibilityLabel="来源地址"
                value={draftReferer}
                onChangeText={setDraftReferer}
                autoCapitalize="none"
                placeholder="包含关键词或域名"
                placeholderTextColor={colors.textMuted}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            {([
              { field: 'begin', label: '开始时间（含）', value: draftBegin, update: setDraftBegin },
              { field: 'end', label: '结束时间（不含）', value: draftEnd, update: setDraftEnd },
            ] as const).map(({ field, label, value, update }) => (
              <View key={field} style={styles.field}>
                <ThemedText type="small" themeColor="textSecondary">{label}</ThemedText>
                {exactTime ? (
                  <TextInput
                    accessibilityLabel={label}
                    value={value}
                    onChangeText={update}
                    autoCapitalize="none"
                    autoCorrect={false}
                    placeholder="2026-12-01T00:00:00.000Z"
                    placeholderTextColor={colors.textMuted}
                    style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
                  />
                ) : <View style={styles.timeRow}>
                  <ActionButton
                    label={value ? formatLocalTime(value) : '选择日期和时间'}
                    accessibilityLabel={value ? `${label}，${formatLocalTime(value)}` : `选择${label}`}
                    variant="secondary"
                    style={styles.timeButton}
                    onPress={() => openTimePicker(field)}
                  />
                  {!!value && <ActionButton label="清除" accessibilityLabel={`清除${label}`} variant="ghost" onPress={() => {
                    update('');
                    setFilterError('');
                  }} />}
                </View>}
              </View>
            ))}
            <ActionButton label={exactTime ? '使用日期和时间选择器' : '输入精确 UTC 时间'} variant="ghost"
              onPress={() => setExactTime((current) => !current)} />
          </View>
          {timePicker && (
            <DateTimePicker
              key={timePicker.mode}
              mode={timePicker.mode}
              value={timePicker.value}
              is24Hour
              accentColor={colors.info}
              positiveButton={{ label: timePicker.mode === 'date' ? '下一步' : '确定' }}
              negativeButton={{ label: '取消' }}
              onDismiss={() => setTimePicker(null)}
              onValueChange={(_, selected) => {
                if (timePicker.mode === 'date') {
                  setTimePicker({ ...timePicker, mode: 'time', value: selected });
                  return;
                }
                selected.setSeconds(0, 0);
                if (timePicker.field === 'begin') setDraftBegin(selected.toISOString());
                else setDraftEnd(selected.toISOString());
                setFilterError('');
                setTimePicker(null);
              }}
            />
          )}
        </FilterDrawer>
      ) : null}

      {detailItem ? (
        <BottomSheet title="浏览记录详情" close={() => setDetailItem(null)}>
          <View style={styles.detailBody}>
            <DetailCard>
              <DetailRow label="页面标题" value={detailItem.pageTitle || '—'} />
              <DetailRow label="页面路径" value={detailItem.pagePath} mono />
              <DetailRow label="站点" value={SITE_LABELS[detailItem.siteCode] || detailItem.siteCode} />
              <DetailRow label="记录 ID" value={detailItem.viewId} mono />
              <DetailRow label="访客 ID" value={detailItem.visitorId || '—'} mono />
              <DetailRow label="用户 ID" value={detailItem.userId || '—'} mono />
              <DetailRow label="文章 ID" value={detailItem.articleId || '—'} mono />
              <DetailRow label="来源地址" value={detailItem.referer || '直接访问'} />
              <DetailRow label="访客 IP" value={detailItem.ipAddress || '—'} mono />
              <DetailRow label="浏览时间" value={formatLocalTime(detailItem.viewTime)} mono />
              <DetailRow label="User-Agent" value={detailItem.userAgent || '—'} />
            </DetailCard>
            {canDelete ? (
              <ActionButton
                label="清理此条浏览明细"
                variant="danger"
                onPress={() => setConfirmDeleteIds([detailItem.viewId])}
                disabled={busy}
              />
            ) : null}
          </View>
        </BottomSheet>
      ) : null}

      {confirmDeleteIds ? (
        <BottomSheet
          title="确认清理浏览记录"
          compact
          dismissDisabled={busy}
          close={() => setConfirmDeleteIds(null)}>
          <View style={styles.confirmBox}>
            <ThemedText type="small" themeColor="textSecondary">
              确认清理已选中的 {confirmDeleteIds.length} 条浏览明细？清理后基于明细的 PV/UV 报表将按原统计规则同步变化，文章累计阅读数不回退。
            </ThemedText>
            <ActionButton
              label={busy ? '清理中…' : `确认清理（${confirmDeleteIds.length} 条）`}
              variant="danger"
              onPress={() => void executeDelete(confirmDeleteIds)}
              disabled={busy}
            />
          </View>
        </BottomSheet>
      ) : null}
      </AdminScreen>
      <ToastPill message={notice?.text} tone={notice?.tone} />
    </>
  );
}

const styles = StyleSheet.create({
  backBtn: { width: 40, height: 40, alignItems: 'center', justifyContent: 'center', borderRadius: Radii.control },
  headerActions: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  list: { gap: 10 },
  card: { borderRadius: Radii.card, borderWidth: 1, padding: 14, gap: 8 },
  cardTop: { flexDirection: 'row', alignItems: 'flex-start', justifyContent: 'space-between', gap: 10 },
  cardTitleWrap: { flex: 1, gap: 2 },
  cardFooter: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 8 },
  filterFields: { gap: 12 },
  field: { gap: 6 },
  input: { minHeight: 48, borderWidth: 1, borderRadius: Radii.control, paddingHorizontal: 12, paddingVertical: 10, fontSize: 15 },
  timeRow: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  timeButton: { flex: 1, minWidth: 0 },
  detailBody: { gap: 12, paddingBottom: 16 },
  confirmBox: { gap: 14, paddingBottom: 12 },
});
