import { Checkbox, Host } from '@expo/ui';
import { DateTimePicker } from '@expo/ui/community/datetime-picker';
import { router, useFocusEffect } from 'expo-router';
import { useCallback, useEffect, useRef, useState } from 'react';
import { ActivityIndicator, StyleSheet, TextInput, View } from 'react-native';

import {
  batchBlockVisitors,
  batchDeleteVisitors,
  batchUnblockVisitors,
  canDeleteVisitor,
  isVisitorBlocked,
  prepareVisitorBatchItems,
  readVisitorDetail,
  readVisitors,
  visitorBlockTarget,
  type VisitorItem,
} from '@/api/visitor';
import { HeaderBackButton } from '@/components/admin-navigation-bar';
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
import { ToolbarButton, type ToolbarAction } from '@/components/toolbar-button';
import { ToastPill, type ToastTone } from '@/components/toast-pill';
import { DASHBOARD_HREF } from '@/constants/routes';
import { cardShadow, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { hasNextPage, isSessionEnded, SessionError, sessionErrorText } from '@/lib/api-client';
import { canBrowseVisitors, hasAllScope, useSession } from '@/session/session';

type BlockedTab = 'all' | '0' | '1';

/** 将服务端时间字符串转换为本地时区展示文本，解析失败时原样返回。 */
function formatLocalTime(iso?: string | null) {
  if (!iso) return '—';
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return iso;
  return date.toLocaleString('zh-CN', { hour12: false });
}

/** 拼接访客的国家、省份和城市展示文本。 */
function formatRegion(item: VisitorItem) {
  return [item.country, item.province, item.city].filter(Boolean).join(' / ') || '未知地域';
}

/** 显示当前 IP 封禁状态。 */
function visitorBlockBadge(item: VisitorItem, blocked = isVisitorBlocked(item)) {
  if (!blocked) return { label: '正常', tone: 'success' } as const;
  return { label: 'IP 已封禁', tone: 'danger' } as const;
}

/** 访客管理页面，支持按封禁状态与地域筛选、查看详情、封禁解封 IP 及删除统计记录。 */
export default function VisitorsScreen() {
  const colors = useTheme();
  const isDark = colors.isDark;
  const { state, restore } = useSession();
  const account = state.phase === 'ready' && canBrowseVisitors(state.account) ? state.account : undefined;
  const generation = account?.generation;

  const canBlock = !!account && hasAllScope(account, 'blog:visitor:block');
  const canUnblock = !!account && hasAllScope(account, 'blog:visitor:unblock');
  const canDelete = !!account && hasAllScope(account, 'blog:visitor:delete');

  const [blockedTab, setBlockedTab] = useState<BlockedTab>('all');
  const [countryFilter, setCountryFilter] = useState('');
  const [provinceFilter, setProvinceFilter] = useState('');
  const [cityFilter, setCityFilter] = useState('');

  const [filterOpen, setFilterOpen] = useState(false);
  const [draftCountry, setDraftCountry] = useState('');
  const [draftProvince, setDraftProvince] = useState('');
  const [draftCity, setDraftCity] = useState('');

  const [rows, setRows] = useState<VisitorItem[]>([]);
  const [total, setTotal] = useState('0');
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState('0');
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<ResourcePageError>();

  const [selecting, setSelecting] = useState(false);
  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);

  const [detailId, setDetailId] = useState<string | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detailError, setDetailError] = useState('');
  const [detailData, setDetailData] = useState<{ visitor: VisitorItem; revision: string } | null>(null);

  // 把“阻止访问（封禁/解封）”和“删除统计数据”严格拆分为独立动作与独立确认抽屉。
  const [blockModalIds, setBlockModalIds] = useState<string[] | null>(null);
  const [blockTargetHint, setBlockTargetHint] = useState('');
  const [blockedUntil, setBlockedUntil] = useState<Date | null>(null);
  const [permanentBlock, setPermanentBlock] = useState(false);
  const [blockPicker, setBlockPicker] = useState<{ mode: 'date' | 'time'; initialDate: Date; minimumDate?: Date } | null>(null);
  const [blockFormError, setBlockFormError] = useState('');

  const [confirmUnblockIds, setConfirmUnblockIds] = useState<string[] | null>(null);
  const [unblockHint, setUnblockHint] = useState('');

  const [confirmDeleteIds, setConfirmDeleteIds] = useState<string[] | null>(null);

  const [notice, setNotice] = useState<{ text: string; tone: ToastTone }>();
  const requestNumber = useRef(0);
  const detailRequest = useRef(0);
  const paging = useRef(false);

  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(() => setNotice(undefined), 3800);
    return () => clearTimeout(timer);
  }, [notice]);

  const canAnyBatch = canBlock || canUnblock || canDelete;
  const activeSelecting = canAnyBatch && selecting;
  const hasRegionFilter = !!(countryFilter || provinceFilter || cityFilter);

  /** 按封禁状态与地域条件分页加载访客列表，并丢弃过期响应。 */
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
        setTotalPages('0');
        setRows([]);
      }

      // 2. 请求访客分页数据并合并到列表状态。
      try {
        const isBlockedParam: 0 | 1 | null = blockedTab === 'all' ? null : (Number(blockedTab) as 0 | 1);
        const result = await readVisitors(generation, {
          page: nextPage,
          pageSize: 20,
          country: countryFilter || undefined,
          province: provinceFilter || undefined,
          city: cityFilter || undefined,
          isBlocked: isBlockedParam,
        });
        if (attempt !== requestNumber.current) return;
        setRows((current) => (nextPage === 1 ? result.records : [...current, ...result.records]));
        if (nextPage === 1) {
          const loadedIds = new Set(result.records.map((row) => row.visitorId));
          setSelectedIds((current) => current.length ? current.filter((id) => loadedIds.has(id)) : current);
        }
        setTotal(result.total);
        setPage(result.page);
        setTotalPages(result.totalPages);
      } catch (failure) {
        if (attempt !== requestNumber.current) return;
        if (isSessionEnded(failure)) void restore();
        else setError({ message: sessionErrorText(failure, '访客列表加载失败'), page: nextPage, pullRefresh });
      } finally {
        // 3. 释放翻页锁并结束加载状态。
        if (attempt === requestNumber.current) {
          paging.current = false;
          setLoading(false);
          setRefreshing(false);
        }
      }
    },
    [blockedTab, cityFilter, countryFilter, generation, provinceFilter, restore],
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
    setTotalPages('0');
    setSelectedIds([]);
  }

  /** 切换访客封禁状态分栏。 */
  function switchTab(next: BlockedTab) {
    if (next === blockedTab) return;
    resetPaging();
    setBlockedTab(next);
  }

  /** 切换单条访客记录的选中状态。 */
  function toggleSelect(id: string) {
    setSelectedIds((prev) => (prev.includes(id) ? prev.filter((item) => item !== id) : [...prev, id]));
  }

  /** 打开访客详情抽屉并拉取最新详情与版本号。 */
  async function openDetail(visitorId: string) {
    if (!generation) return;
    const attempt = ++detailRequest.current;
    setDetailId(visitorId);
    setDetailLoading(true);
    setDetailError('');
    setDetailData(null);
    try {
      const result = await readVisitorDetail(generation, visitorId);
      if (attempt !== detailRequest.current) return;
      setDetailData(result);
    } catch (failure) {
      if (attempt !== detailRequest.current) return;
      if (isSessionEnded(failure)) {
        setDetailId(null);
        void restore();
      } else {
        setDetailError(sessionErrorText(failure, '访客详情加载失败'));
      }
    } finally {
      if (attempt === detailRequest.current) setDetailLoading(false);
    }
  }

  /** 打开封禁 IP 确认抽屉，等待选定截止时间或永久封禁。 */
  function openBlockModal(ids: string[], hint: string) {
    setBlockModalIds(ids);
    setBlockTargetHint(hint);
    setBlockedUntil(null);
    setPermanentBlock(false);
    setBlockPicker(null);
    setBlockFormError('');
  }

  /** 打开日期或时间选择器，首次选日期时预填一小时后的时间。 */
  function openBlockPicker(mode: 'date' | 'time') {
    const now = new Date();
    setBlockPicker({
      mode,
      initialDate: blockedUntil ?? new Date(now.getTime() + 60 * 60 * 1000),
      minimumDate: mode === 'date' ? now : undefined,
    });
  }

  /** 仍需核对实时封禁和 IP 状态，但不能用新版本替换详情中已确认的版本。 */
  async function prepareTargets(generation: string, ids: string[]) {
    const attempt = requestNumber.current;
    const result = await prepareVisitorBatchItems(generation, ids, () => attempt !== requestNumber.current);
    if (attempt !== requestNumber.current) {
      throw new SessionError('ABORTED');
    }
    const target = result.items.find((item) => item.id === detailId);
    if (target && detailData && detailData.visitor.visitorId === target.id && detailData.revision !== target.revision) {
      await openDetail(target.id);
      throw new SessionError('REVISION_CONFLICT');
    }
    return result;
  }

  /** 校验封禁截止时间并批量封禁目标访客对应的 IP。 */
  async function executeBlock() {
    if (!generation || !blockModalIds || busy) return;

    // 1. 临时封禁必须选定未来的结束时间。
    if (!permanentBlock && (!blockedUntil || blockedUntil <= new Date())) {
      setBlockFormError('请选择晚于当前时间的结束时间，或勾选永久封禁');
      return;
    }
    const untilIso = permanentBlock ? null : blockedUntil?.toISOString() ?? null;

    // 2. 读取最新详情与版本号，确认每条记录均存在可封禁 IP 后提交封禁。
    setBlockFormError('');
    setBusy(true);
    try {
      const { items, details } = await prepareTargets(generation, blockModalIds);
      if (!details.every((row) => !!visitorBlockTarget(row))) {
        setBlockFormError('所选记录中包含没有可封禁 IP 的访客');
        return;
      }
      const drifted = details.some((detail) => {
        const listed = rows.find((item) => item.visitorId === detail.visitorId);
        return listed ? visitorBlockTarget(listed) !== visitorBlockTarget(detail) : false;
      });
      if (drifted) {
        setBlockFormError('所选访客的最新 IP 已变化，请刷新列表后重新确认');
        return;
      }
      await batchBlockVisitors(generation, items, untilIso);

      // 3. 关闭弹窗、清理多选，并刷新详情和列表。
      const count = blockModalIds.length;
      setBlockModalIds(null);
      setSelectedIds([]);
      setSelecting(false);
      setNotice({ text: `已封禁 ${count} 条访客记录对应的 IP`, tone: 'success' });
      if (detailId && blockModalIds.includes(detailId)) {
        void openDetail(detailId);
      }
      resetPaging();
      void load(1);
    } catch (failure) {
      if (failure instanceof SessionError && failure.code === 'ABORTED') {
        return;
      }
      if (isSessionEnded(failure)) {
        setBlockModalIds(null);
        void restore();
      } else {
        setBlockFormError(sessionErrorText(failure, '封禁访客 IP 失败'));
      }
    } finally {
      setBusy(false);
    }
  }

  /** 批量解除访客封禁，提交前校验目标记录仍处于有效封禁状态。 */
  async function executeUnblock(ids: string[]) {
    if (!generation || busy || ids.length === 0) return;
    setBusy(true);
    try {
      // 1. 获取最新详情与版本号，确认全部目标处于封禁中。
      const { items, details } = await prepareTargets(generation, ids);
      if (!details.every(isVisitorBlocked)) {
        setConfirmUnblockIds(null);
        setNotice({ text: '所选记录中包含未封禁或已过期的访客', tone: 'error' });
        return;
      }
      const drifted = details.some((detail) => {
        const listed = rows.find((item) => item.visitorId === detail.visitorId);
        return listed ? listed.blockedIpAddress !== detail.blockedIpAddress : false;
      });
      if (drifted) {
        setConfirmUnblockIds(null);
        setNotice({ text: '所选访客的封禁 IP 已变化，请刷新列表后重试', tone: 'warning' });
        return;
      }
      await batchUnblockVisitors(generation, items);

      // 2. 清理确认弹窗与多选，同步刷新详情和列表。
      setConfirmUnblockIds(null);
      setSelectedIds([]);
      setSelecting(false);
      setNotice({ text: `已解除 ${ids.length} 条访客封禁`, tone: 'success' });
      if (detailId && ids.includes(detailId)) {
        void openDetail(detailId);
      }
      resetPaging();
      void load(1);
    } catch (failure) {
      if (failure instanceof SessionError && failure.code === 'ABORTED') {
        return;
      }
      if (isSessionEnded(failure)) void restore();
      else setNotice({ text: sessionErrorText(failure, '解除封禁失败'), tone: 'error' });
    } finally {
      setBusy(false);
    }
  }

  /** 批量删除访客统计记录，提交前确认不包含生效中的 IP 封禁记录。 */
  async function executeDelete(ids: string[]) {
    if (!generation || busy || ids.length === 0) return;
    setBusy(true);
    try {
      // 1. 拉取最新详情与版本号，校验是否满足删除条件。
      const { items, details } = await prepareTargets(generation, ids);
      if (!details.every(canDeleteVisitor)) {
        setConfirmDeleteIds(null);
        setNotice({ text: '生效中的 IP 封禁记录需先解封，才能删除统计记录', tone: 'error' });
        return;
      }
      await batchDeleteVisitors(generation, items);

      // 2. 关闭弹窗与关联详情，重置分页列表。
      setConfirmDeleteIds(null);
      setSelectedIds([]);
      setSelecting(false);
      if (detailId && ids.includes(detailId)) {
        setDetailId(null);
      }
      setNotice({ text: `已删除 ${ids.length} 条访客统计记录`, tone: 'success' });
      resetPaging();
      void load(1);
    } catch (failure) {
      if (failure instanceof SessionError && failure.code === 'ABORTED') {
        return;
      }
      if (isSessionEnded(failure)) void restore();
      else setNotice({ text: sessionErrorText(failure, '删除访客统计记录失败'), tone: 'error' });
    } finally {
      setBusy(false);
    }
  }

  if (!account) return null;

  const allVisibleSelected = rows.length > 0 && rows.every((row) => selectedIds.includes(row.visitorId));
  const selectionActions: SelectionAction[] = [
    ...(canBlock
      ? [
          {
            key: 'block',
            label: '封禁 IP',
            variant: 'warning' as const,
            onPress: () =>
              openBlockModal(
                [...selectedIds],
                `将封禁已选中的 ${selectedIds.length} 条访客对应的 IP，共用该 IP 的访客均无法访问公开内容或发表互动。`,
              ),
          },
        ]
      : []),
    ...(canUnblock
      ? [
          {
            key: 'unblock',
            label: '解封',
            variant: 'success' as const,
            onPress: () => {
              setUnblockHint(`解除已选中的 ${selectedIds.length} 条访客封禁？同 IP 的其他封禁记录仍然有效。`);
              setConfirmUnblockIds([...selectedIds]);
            },
          },
        ]
      : []),
    ...(canDelete
      ? [
          {
            key: 'delete',
            label: '删除统计',
            variant: 'danger' as const,
            onPress: () => setConfirmDeleteIds([...selectedIds]),
          },
        ]
      : []),
  ];

  /** 退出多选并清空已选项。 */
  function exitSelection() {
    setSelecting(false);
    setSelectedIds([]);
  }

  const filterAction = {
    icon: 'filter',
    label: '地域筛选',
    active: hasRegionFilter,
    onPress: () => {
      setDraftCountry(countryFilter);
      setDraftProvince(provinceFilter);
      setDraftCity(cityFilter);
      setFilterOpen(true);
    },
  } satisfies ToolbarAction;

  return (
    <>
      <AdminScreen
        title="访客管理"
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
        onRefresh={() => {
          paging.current = false;
          void load(1, true);
        }}>
        <View style={styles.filterRow}>
          <ThemedText type="small" themeColor="textSecondary" style={styles.filterSummary}>
            共 {total} 位 · 封禁 IP 与删除统计分开操作
          </ThemedText>
          <ToolbarButton {...filterAction} text="筛选" />
        </View>

        {activeSelecting ? (
          <SelectionBar
            selectedCount={selectedIds.length}
            allVisibleSelected={allVisibleSelected}
            busy={busy}
            actions={selectionActions}
            onToggleSelectAll={() =>
              setSelectedIds(allVisibleSelected ? [] : rows.map((row) => row.visitorId))
            }
            onClear={() => setSelectedIds([])}
          />
        ) : null}

      <SegmentedControl<BlockedTab>
        value={blockedTab}
        onChange={switchTab}
        options={[
          { value: 'all', label: '全部访客' },
          { value: '0', label: '正常' },
          { value: '1', label: '已封禁' },
        ]}
      />

      {loading && rows.length === 0 ? <ResourceListSkeleton count={4} /> : null}
      {!loading && error ? <ResourceErrorCard message={error.message} onRetry={() => void load(error.page, error.pullRefresh)} /> : null}
      {!loading && !error && rows.length === 0 ? (
        <ResourceEmptyCard icon={{ ios: 'person.crop.circle', android: 'badge' }} title="暂无访客记录" />
      ) : null}

      {rows.length > 0 ? (
        <View style={styles.list}>
          {rows.map((item) => {
            const selected = selectedIds.includes(item.visitorId);
            const blocked = isVisitorBlocked(item);
            return (
              <PressableScale
                key={item.visitorId}
                accessibilityRole="button"
                onPress={() => (activeSelecting ? toggleSelect(item.visitorId) : void openDetail(item.visitorId))}
                onLongPress={() => {
                  if (!canAnyBatch) return;
                  setSelecting(true);
                  toggleSelect(item.visitorId);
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
                      {item.ipAddress || '未知 IP'}
                    </ThemedText>
                    <ThemedText type="small" themeColor="textSecondary" numberOfLines={1}>
                      {formatRegion(item)}
                    </ThemedText>
                  </View>
                  <AdminBadge
                    {...visitorBlockBadge(item, blocked)}
                    pill
                  />
                </View>
                <View style={styles.cardFooter}>
                  <ThemedText type="small" themeColor="textMuted">
                    浏览 {item.totalViews} 次 · 最近 {formatLocalTime(item.lastVisitTime)}
                  </ThemedText>
                </View>
              </PressableScale>
            );
          })}
        </View>
      ) : null}

      {hasNextPage(page, totalPages) && !loading ? (
        <ActionButton label="加载更多" variant="secondary" onPress={() => void load(page + 1)} />
      ) : null}

      {filterOpen ? (
        <FilterDrawer
          title="按地域精确筛选"
          close={() => setFilterOpen(false)}
          onReset={() => {
            setFilterOpen(false);
            if (hasRegionFilter) {
              resetPaging();
              setCountryFilter('');
              setProvinceFilter('');
              setCityFilter('');
            }
          }}
          onApply={() => {
            setFilterOpen(false);
            const country = draftCountry.trim();
            const province = draftProvince.trim();
            const city = draftCity.trim();
            if (country === countryFilter && province === provinceFilter && city === cityFilter) return;
            resetPaging();
            setCountryFilter(country);
            setProvinceFilter(province);
            setCityFilter(city);
          }}>
          <View style={styles.filterFields}>
            <View style={styles.field}>
              <ThemedText type="small" themeColor="textSecondary">
                国家（精确匹配）
              </ThemedText>
              <TextInput
                value={draftCountry}
                onChangeText={setDraftCountry}
                maxLength={64}
                placeholder="例如：中国"
                placeholderTextColor={colors.textMuted}
                style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
              />
            </View>
            <View style={styles.field}>
              <ThemedText type="small" themeColor="textSecondary">
                省份（精确匹配）
              </ThemedText>
              <TextInput
                value={draftProvince}
                onChangeText={setDraftProvince}
                maxLength={64}
                placeholder="例如：北京"
                placeholderTextColor={colors.textMuted}
                style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
              />
            </View>
            <View style={styles.field}>
              <ThemedText type="small" themeColor="textSecondary">
                城市（精确匹配）
              </ThemedText>
              <TextInput
                value={draftCity}
                onChangeText={setDraftCity}
                maxLength={64}
                placeholder="例如：北京"
                placeholderTextColor={colors.textMuted}
                style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
              />
            </View>
          </View>
        </FilterDrawer>
      ) : null}

      {detailId ? (
        <BottomSheet title="访客详情" close={() => setDetailId(null)}>
          {detailLoading ? (
            <View style={styles.centerBox}>
              <ActivityIndicator color={colors.text} />
            </View>
          ) : detailError ? (
            <ResourceErrorCard message={detailError} onRetry={() => void openDetail(detailId)} />
          ) : detailData ? (
            <View style={styles.detailBody}>
              <DetailCard>
                <DetailRow label="访客 ID" value={detailData.visitor.visitorId} mono />
                <DetailRow label="统计标识" value={detailData.visitor.fingerprint} mono />
                <DetailRow label="最近访问 IP" value={detailData.visitor.ipAddress || '—'} mono />
                <DetailRow label="本条封禁">
                  <AdminBadge {...visitorBlockBadge(detailData.visitor)} dot />
                </DetailRow>
                {isVisitorBlocked(detailData.visitor) && detailData.visitor.blockedIpAddress && (
                  <DetailRow label="当前封禁 IP">
                    <ThemedText type="small" themeColor="danger">
                      {detailData.visitor.blockedIpAddress}（
                      {detailData.visitor.blockedUntil
                        ? `至 ${formatLocalTime(detailData.visitor.blockedUntil)}`
                        : '永久封禁'}
                      ）
                    </ThemedText>
                  </DetailRow>
                )}
                <DetailRow label="地域" value={formatRegion(detailData.visitor)} />
                <DetailRow label="浏览次数" value={detailData.visitor.totalViews} mono />
                <DetailRow label="首次访问" value={formatLocalTime(detailData.visitor.firstVisitTime)} mono />
                <DetailRow label="最近访问" value={formatLocalTime(detailData.visitor.lastVisitTime)} mono />
                <DetailRow label="User-Agent" value={detailData.visitor.userAgent || '—'} />
              </DetailCard>

              {/* 动作 1：阻止访问（封禁 / 解封） */}
              <View style={[styles.actionSection, { borderColor: colors.hairline }]}>
                <ThemedText type="small" themeColor="textSecondary">
                  访问控制（阻止或恢复公开站访问）
                </ThemedText>
                <View style={styles.detailActions}>
                  {canBlock && visitorBlockTarget(detailData.visitor) ? (
                    <ActionButton
                      label="封禁该 IP（阻止访问）"
                      variant="warning"
                      onPress={() =>
                        openBlockModal(
                          [detailData.visitor.visitorId],
                          `${visitorBlockTarget(detailData.visitor)} 下的访客将无法读取公开内容、发表评论或留言。`,
                        )
                      }
                      disabled={busy}
                    />
                  ) : null}
                  {canUnblock && isVisitorBlocked(detailData.visitor) ? (
                    <ActionButton
                      variant="success"
                      label="解除封禁"
                      onPress={() => {
                        const targetIp = detailData.visitor.blockedIpAddress;
                        setUnblockHint(`解除本条记录对 ${targetIp} 的封禁？同 IP 的其他封禁记录仍然有效。`);
                        setConfirmUnblockIds([detailData.visitor.visitorId]);
                      }}
                      disabled={busy}
                    />
                  ) : null}
                </View>
              </View>

              {/* 动作 2：删除统计数据 */}
              {canDelete ? (
                <View style={[styles.actionSection, { borderColor: colors.hairline }]}>
                  <ThemedText type="small" themeColor="textSecondary">
                    统计数据清理（浏览明细保留，访客关联置空）
                  </ThemedText>
                  {!canDeleteVisitor(detailData.visitor) ? (
                    <ThemedText type="small" themeColor="textMuted">
                      该记录存在生效中的 IP 封禁，请先解除封禁后再删除统计记录。
                    </ThemedText>
                  ) : null}
                  <ActionButton
                    label="删除访客统计记录"
                    variant="danger"
                    onPress={() => setConfirmDeleteIds([detailData.visitor.visitorId])}
                    disabled={busy || !canDeleteVisitor(detailData.visitor)}
                  />
                </View>
              ) : null}
            </View>
          ) : null}
        </BottomSheet>
      ) : null}

      {/* 封禁 IP 独立确认抽屉 */}
      {blockModalIds ? (
        <BottomSheet
          title="封禁访客 IP（阻止访问）"
          compact
          dismissDisabled={busy}
          close={() => setBlockModalIds(null)}>
          <View style={styles.confirmBox}>
            <ThemedText type="small" themeColor="textSecondary">
              {blockTargetHint}
            </ThemedText>
            <View style={styles.field}>
              <Host
                matchContents={{ vertical: true }}
                seedColor={colors.info}
                colorScheme={isDark ? 'dark' : 'light'}
                style={styles.permanentCheck}>
                <Checkbox label="永久封禁" value={permanentBlock} disabled={busy} onValueChange={(value) => {
                  setPermanentBlock(value);
                  setBlockFormError('');
                }} />
              </Host>
              {!permanentBlock && (
                <>
                  <ThemedText type="smallBold">封禁结束时间</ThemedText>
                  <View style={styles.expiryActions}>
                    <ActionButton
                      label={blockedUntil ? blockedUntil.toLocaleDateString('zh-CN') : '选择日期'}
                      accessibilityLabel={blockedUntil ? `修改日期，${blockedUntil.toLocaleDateString('zh-CN')}` : '选择日期'}
                      variant="secondary"
                      style={styles.expiryButton}
                      disabled={busy}
                      onPress={() => openBlockPicker('date')}
                    />
                    <ActionButton
                      label={blockedUntil ? blockedUntil.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', hour12: false }) : '选择时间'}
                      variant="secondary"
                      style={styles.expiryButton}
                      disabled={busy || !blockedUntil}
                      onPress={() => openBlockPicker('time')}
                    />
                  </View>
                </>
              )}
              {blockPicker && (
                <DateTimePicker
                  key={blockPicker.mode}
                  mode={blockPicker.mode}
                  value={blockPicker.initialDate}
                  minimumDate={blockPicker.minimumDate}
                  is24Hour
                  themeVariant={isDark ? 'dark' : 'light'}
                  positiveButton={{ label: '确定' }}
                  negativeButton={{ label: '取消' }}
                  onDismiss={() => setBlockPicker(null)}
                  onValueChange={(_, selected) => {
                    selected.setSeconds(0, 0);
                    setBlockedUntil(selected);
                    setBlockFormError('');
                    setBlockPicker(null);
                  }}
                />
              )}
            </View>
            {blockFormError ? (
              <ThemedText type="small" style={{ color: colors.danger }}>
                {blockFormError}
              </ThemedText>
            ) : null}
            <ActionButton
              label={busy ? '提交中…' : `确认封禁（${blockModalIds.length} 条）`}
              variant="warning"
              onPress={() => void executeBlock()}
              disabled={busy}
            />
          </View>
        </BottomSheet>
      ) : null}

      {/* 解封独立确认抽屉 */}
      {confirmUnblockIds ? (
        <BottomSheet
          title="确认解除封禁"
          compact
          dismissDisabled={busy}
          close={() => setConfirmUnblockIds(null)}>
          <View style={styles.confirmBox}>
            <ThemedText type="small" themeColor="textSecondary">
              {unblockHint}
            </ThemedText>
            <ActionButton
              variant="success"
              label={busy ? '处理中…' : `确认解封（${confirmUnblockIds.length} 条）`}
              onPress={() => void executeUnblock(confirmUnblockIds)}
              disabled={busy}
            />
          </View>
        </BottomSheet>
      ) : null}

      {/* 删除统计记录独立确认抽屉 */}
      {confirmDeleteIds ? (
        <BottomSheet
          title="确认删除访客统计记录"
          compact
          dismissDisabled={busy}
          close={() => setConfirmDeleteIds(null)}>
          <View style={styles.confirmBox}>
            <ThemedText type="small" themeColor="textSecondary">
              确认删除已选中的 {confirmDeleteIds.length} 条访客统计记录？关联浏览明细会保留且访客 ID 置空，UV 可能减少，PV 不变。
            </ThemedText>
            <ActionButton
              label={busy ? '删除中…' : `确认删除统计（${confirmDeleteIds.length} 条）`}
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
  filterSummary: {
    flex: 1,
  },
  filterRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 8,
  },
  permanentCheck: { width: '100%' },
  expiryActions: { flexDirection: 'row', gap: 8 },
  expiryButton: { flex: 1 },
  list: { gap: 10 },
  card: { borderRadius: Radii.card, borderWidth: 1, padding: 14, gap: 8 },
  cardTop: { flexDirection: 'row', alignItems: 'flex-start', justifyContent: 'space-between', gap: 10 },
  cardTitleWrap: { flex: 1, gap: 2 },
  cardFooter: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  centerBox: { paddingVertical: 28, alignItems: 'center' },
  filterFields: { gap: 12 },
  field: { gap: 6 },
  input: { borderWidth: 1, borderRadius: Radii.control, paddingHorizontal: 12, paddingVertical: 10, fontSize: 15 },
  detailBody: { gap: 12, paddingBottom: 16 },
  actionSection: { borderWidth: 1, borderRadius: Radii.control, padding: 12, gap: 8 },
  detailActions: { gap: 8 },
  confirmBox: { gap: 14, paddingBottom: 12 },
});
