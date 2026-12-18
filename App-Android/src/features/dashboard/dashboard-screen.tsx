import { router, useFocusEffect, useIsFocused } from 'expo-router';
import { SymbolView, type SymbolViewProps } from 'expo-symbols';
import { useCallback, useEffect, useState } from 'react';
import { StyleSheet, View } from 'react-native';

import { readViewTrend, type ViewTrendRow } from '@/api/statistics';
import { AdminBadge } from '@/components/admin-badge';
import { AdminScreen } from '@/components/admin-screen';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ResourceErrorCard } from '@/components/resource-state-view';
import { RollingNumber } from '@/components/rolling-number';
import { SkeletonBox } from '@/components/skeleton';
import { ThemedText } from '@/components/themed-text';
import { reviewQueues } from '@/constants/review-queues';
import { CATEGORIES_HREF, managePageHref } from '@/constants/routes';
import { cardShadow, Fonts, Radii } from '@/constants/theme';
import { statisticsChartColor } from '@/features/statistics/statistics-chart-color';
import { utcStatisticsDate } from '@/features/statistics/statistics-range';
import { useTheme } from '@/hooks/use-theme';
import { isSessionEnded } from '@/lib/api-client';
import type { PageComponentKey, ResolvedPage } from '@/session/navigation';
import {
  canBrowseArticles,
  canBrowseReview,
  canBrowseStatistics,
  getVisibleMenuGroups,
  useSession,
} from '@/session/session';

/** 打开管理页，审核队列复用已有页签。 */
function openManagementPage(component: PageComponentKey) {
  if (component === 'content/comment/index') {
    router.navigate({ pathname: '/review', params: { queue: 'comments' } });
    return;
  }
  if (component === 'content/message/index') {
    router.navigate({ pathname: '/review', params: { queue: 'messages' } });
    return;
  }
  if (component === 'content/category/index') {
    router.push(CATEGORIES_HREF);
    return;
  }
  router.push(managePageHref(component));
}

const shortcutPriority = [
  'content/category/index',
  'content/tag/index',
  'content/file/index',
  'content/link/index',
  'statistics/view/index',
  'home/profile/index',
] satisfies PageComponentKey[];

const shortcutLimit = 6;

/** 工作台首页：承接 Web 看板问候与语义色，聚焦待审入口、写作快捷与今日访问。 */
export default function DashboardScreen() {
  const colors = useTheme();
  const isDark = colors.isDark;
  const focused = useIsFocused();
  const { state, summary, refreshing, refreshSummary, restore } = useSession();
  const [showAll, setShowAll] = useState(false);
  const [statisticsRefresh, setStatisticsRefresh] = useState(0);
  const [today, setToday] = useState(() => utcStatisticsDate());
  const generation = state.phase === 'ready' && canBrowseStatistics(state.account)
    ? state.account.generation
    : undefined;
  const [trend, setTrend] = useState<{ generation: string; date: string; rows: ViewTrendRow[]; failed?: boolean }>();

  useFocusEffect(useCallback(() => {
    setToday(utcStatisticsDate());
  }, []));

  useEffect(() => {
    if (!focused || !generation) return;
    let active = true;
    const begin = utcStatisticsDate(-6, Date.parse(today));
    void readViewTrend(generation, { begin, end: today }).then(
      (rows) => {
        if (active) setTrend({ generation, date: today, rows });
      },
      (failure) => {
        if (!active) return;
        if (isSessionEnded(failure)) {
          void restore();
          return;
        }
        setTrend((previous) => ({
          generation,
          date: today,
          rows: previous?.generation === generation && previous.date === today ? previous.rows : [],
          failed: true,
        }));
      },
    );
    return () => { active = false; };
  }, [focused, generation, restore, statisticsRefresh, today]);

  function refreshDashboard() {
    setToday(utcStatisticsDate());
    setStatisticsRefresh((current) => current + 1);
    void refreshSummary();
  }

  if (state.phase !== 'ready') return null;

  const { account } = state;
  const { user } = account;
  const displayName = user.nickname || user.username;
  const failed = summary?.status === 'failed';
  const updating = refreshing || summary?.status === 'refreshing';
  const loading = updating || !summary;
  const values = { comments: summary?.pendingCommentCount, messages: summary?.pendingMessageCount };
  const pendingQueues = reviewQueues.filter(
    ({ queue }) =>
      canBrowseReview(account, queue) && (values[queue] !== undefined || (loading && !summary?.asOf)),
  );
  const status = updating ? '正在刷新' : failed ? '刷新失败' : summary?.lastSuccessAt ? '已同步' : '等待刷新';
  const syncedTime = summary?.lastSuccessAt
    ? new Date(summary.lastSuccessAt).toLocaleTimeString('zh-CN', { hour12: false })
    : undefined;
  const canCreateArticle =
    canBrowseArticles(account) && account.capabilities.permissionCodes.includes('blog:article:create');
  const canViewStatistics = generation !== undefined;
  const currentTrend = trend && trend.generation === generation && trend.date === today ? trend : undefined;
  const rows = currentTrend?.rows ?? [];
  const todayRow = rows.find((row) => row.date === today);
  const summaryViews = !summary?.statisticsDate || summary.statisticsDate === today ? summary?.pageViewCount : undefined;
  const todayViews = summaryViews ?? todayRow?.pageViewCount;
  const todayVisitors = todayRow?.visitorCount;
  const managementItems = getVisibleMenuGroups(account)
    .flatMap((group) => group.items)
    .filter(({ component }) => {
      // 文章由底部页签打开，报表由今日访问打开，待办保留对应审核队列的入口。
      switch (component) {
        case 'content/article/index':
        case 'statistics/overview/index':
          return false;
        case 'content/comment/index':
          return !pendingQueues.some(({ queue }) => queue === 'comments');
        case 'content/message/index':
          return !pendingQueues.some(({ queue }) => queue === 'messages');
        default:
          return true;
      }
    });
  const priorityItems = shortcutPriority.flatMap((key) => managementItems.filter((item) => item.component === key));
  const shortcuts = [
    ...priorityItems,
    ...managementItems.filter((item) => !priorityItems.includes(item)),
  ];

  function renderShortcut(item: ResolvedPage) {
    return (
      <PressableScale
        key={item.component}
        accessibilityRole="button"
        accessibilityLabel={item.title}
        onPress={() => openManagementPage(item.component)}
        style={[
          styles.menuCard,
          { backgroundColor: colors.surface, borderColor: colors.hairline },
          cardShadow(isDark),
        ]}>
        <View style={[styles.iconChip, { backgroundColor: colors.backgroundElement }]}>
          <SymbolView
            name={item.entry.icon as SymbolViewProps['name']}
            size={16}
            tintColor={colors.textSecondary}
            accessible={false}
          />
        </View>
        <ThemedText type="smallBold" style={styles.menuTitle}>{item.title}</ThemedText>
      </PressableScale>
    );
  }

  return (
    <AdminScreen
      title={`你好，${displayName}.`}
      titleNode={
        <ThemedText accessibilityRole="header" type="title" style={styles.greeting}>
          {`你好，${displayName}`}
          <ThemedText type="title" themeColor="textMuted">
            .
          </ThemedText>
        </ThemedText>
      }
      refreshing={refreshing}
      onRefresh={refreshDashboard}>
      <View style={styles.statusRow}>
        {pendingQueues.length > 0 && (
          <ThemedText accessibilityRole="header" type="smallBold" themeColor="textSecondary">
            待办
          </ThemedText>
        )}
        <View style={styles.syncMeta}>
          <AdminBadge
            label={status}
            tone={failed ? 'danger' : status === '已同步' ? 'success' : 'neutral'}
            dot
            pill
          />
          {syncedTime && (
            <ThemedText type="code" themeColor="textMuted" style={styles.utcLabel}>
              {syncedTime}
            </ThemedText>
          )}
        </View>
      </View>

      {failed && !updating && (
        <ResourceErrorCard
          message="摘要同步失败，请检查网络后重试"
          retryLabel="重新同步"
          onRetry={refreshDashboard}
        />
      )}

      {pendingQueues.length > 0 && (
        <View style={styles.cards}>
          {pendingQueues.map(({ queue, title, accent, accentBackground }) => {
            const count = values[queue];
            const hasPending = count !== undefined && count !== '0';
            return (
              <PressableScale
                key={queue}
                accessibilityRole="button"
                accessibilityLabel={count !== undefined ? `${title} ${count}` : title}
                onPress={() => router.navigate({ pathname: '/review', params: { queue } })}
                style={[
                  styles.todoCard,
                  pendingQueues.length === 1 && styles.fullCard,
                  { backgroundColor: colors.surface, borderColor: colors.hairline },
                  cardShadow(isDark),
                ]}>
                <View style={styles.cardTop}>
                  <View style={[styles.iconChip, { backgroundColor: colors[accentBackground] }]}>
                    <SymbolView
                      name={
                        queue === 'comments'
                          ? { ios: 'bubble.left', android: 'chat_bubble' }
                          : { ios: 'envelope', android: 'mail' }
                      }
                      size={18}
                      tintColor={colors[accent]}
                      accessible={false}
                    />
                  </View>
                  <SymbolView
                    name={{ ios: 'chevron.right', android: 'chevron_right' }}
                    size={16}
                    tintColor={colors.textMuted}
                    accessible={false}
                  />
                </View>
                <View style={styles.cardBottom}>
                  {count !== undefined ? (
                    <RollingNumber
                      value={count}
                      themeColor={hasPending ? accent : 'text'}
                      style={styles.todoNumber}
                    />
                  ) : (
                    <SkeletonBox width={52} height={32} radius={8} />
                  )}
                  <ThemedText type="small" themeColor="textSecondary" style={styles.todoLabel}>
                    {title}
                  </ThemedText>
                </View>
              </PressableScale>
            );
          })}
        </View>
      )}

      {canCreateArticle && (
        <ActionButton
          label="写文章"
          onPress={() => router.push('/article-editor')}
          leading={
            <SymbolView
              name={{ ios: 'square.and.pencil', android: 'edit_square' }}
              size={18}
              tintColor={colors.actionText}
              accessible={false}
            />
          }
          style={styles.writeButton}
        />
      )}

      {(todayViews !== undefined || canViewStatistics) && (
        <View style={styles.section}>
          <View style={styles.sectionHeading}>
            <ThemedText accessibilityRole="header" type="smallBold" themeColor="textSecondary">
              今日访问
            </ThemedText>
            <ThemedText type="code" themeColor="textMuted" style={styles.utcLabel}>
              {today} UTC
            </ThemedText>
          </View>
          <View style={styles.cards}>
            <TrafficMetric label="今日浏览（PV）" value={todayViews} />
            {canViewStatistics && <TrafficMetric label="今日访客（UV）" value={todayVisitors} />}
          </View>
          {currentTrend?.failed && (
            <ResourceErrorCard
              message="统计数据加载失败"
              onRetry={() => setStatisticsRefresh((current) => current + 1)}
            />
          )}
          {canViewStatistics && (
            <PressableScale
              accessibilityRole="button"
              accessibilityLabel={rows.length > 1 ? '近 7 日浏览与访客趋势，查看统计报表' : '查看统计报表'}
              onPress={() => router.push('/statistics')}
              style={[
                styles.trendCard,
                { backgroundColor: colors.surface, borderColor: colors.hairline },
                cardShadow(isDark),
              ]}>
              <View style={styles.sectionHeading}>
                <ThemedText type="smallBold">{rows.length > 1 ? '近 7 日趋势' : '统计报表'}</ThemedText>
                <SymbolView name={{ ios: 'chevron.right', android: 'chevron_right' }}
                  size={16} tintColor={colors.textMuted} accessible={false} />
              </View>
              {rows.length > 1 && <TrafficTrend rows={rows} />}
            </PressableScale>
          )}
        </View>
      )}

      {shortcuts.length > 0 && (
        <View style={styles.section}>
          <ThemedText accessibilityRole="header" type="smallBold" themeColor="textSecondary">
            快捷管理
          </ThemedText>
          <View style={styles.cards}>
            {shortcuts.slice(0, shortcutLimit).map(renderShortcut)}
          </View>
          {shortcuts.length > shortcutLimit && (
            <PressableScale
              accessibilityRole="button"
              accessibilityState={{ expanded: showAll }}
              onPress={() => setShowAll((current) => !current)}
              style={[styles.moreButton, { borderColor: colors.border, backgroundColor: colors.secondaryAction }]}>
              <ThemedText type="smallBold">{showAll ? '收起管理入口' : '更多管理'}</ThemedText>
              <SymbolView
                name={showAll ? { ios: 'chevron.up', android: 'expand_less' } : { ios: 'chevron.down', android: 'expand_more' }}
                size={16}
                tintColor={colors.textMuted}
                accessible={false}
              />
            </PressableScale>
          )}
          {showAll && shortcuts.length > shortcutLimit && (
            <View style={styles.cards}>{shortcuts.slice(shortcutLimit).map(renderShortcut)}</View>
          )}
        </View>
      )}
    </AdminScreen>
  );
}

function TrafficMetric({ label, value }: { label: string; value: string | undefined }) {
  const colors = useTheme();
  return (
    <View style={[styles.kpiCard, { backgroundColor: colors.surface, borderColor: colors.hairline }, cardShadow(colors.isDark)]}>
      <ThemedText type="caption" themeColor="textSecondary">{label}</ThemedText>
      {value === undefined
        ? <ThemedText style={styles.kpiNumber} accessibilityLabel="暂无数据">—</ThemedText>
        : <RollingNumber value={value} style={styles.kpiNumber} />}
    </View>
  );
}

const chartHeight = 60;

/** 用同一数值范围绘制最近七个 UTC 自然日的 PV 和 UV。 */
function TrafficTrend({ rows }: { rows: ViewTrendRow[] }) {
  const colors = useTheme();
  const [width, setWidth] = useState(0);
  const series = [
    {
      label: 'PV',
      color: statisticsChartColor(0, 2, colors.isDark),
      dashed: false,
      counts: rows.map((row) => BigInt(row.pageViewCount)),
    },
    {
      label: 'UV',
      color: statisticsChartColor(1, 2, colors.isDark),
      dashed: colors.isDark,
      counts: rows.map((row) => BigInt(row.visitorCount)),
    },
  ];
  const max = series.flatMap(({ counts }) => counts).reduce((a, b) => a > b ? a : b, 1n);
  const step = width / Math.max(1, rows.length - 1);
  // 只将屏幕坐标转为浮点数，保留千分之一像素。
  const y = (count: bigint) => chartHeight - Number(count * BigInt(chartHeight * 1000) / max) / 1000;

  return (
    <View aria-hidden style={styles.trendContent}>
      <View style={styles.legend}>
        {series.map(({ label, color, dashed }) => (
          <View style={styles.legendItem} key={label}>
            {dashed ? (
              <View style={styles.dashedLine}>
                <View style={[styles.legendDash, { backgroundColor: color }]} />
                <View style={[styles.legendDash, { backgroundColor: color }]} />
              </View>
            ) : (
              <View style={[styles.legendSwatch, { backgroundColor: color }]} />
            )}
            <ThemedText type="caption" themeColor="textSecondary">{label}</ThemedText>
          </View>
        ))}
      </View>
      <View onLayout={(event) => setWidth(event.nativeEvent.layout.width)} style={styles.chart}>
        {width > 0 && series.flatMap(({ label, color, dashed, counts }) => counts.slice(1).map((count, index) => {
          const fromY = y(counts[index]);
          const toY = y(count);
          const rise = toY - fromY;
          const length = Math.hypot(step, rise);
          const angle = Math.atan2(rise, step);
          const dashCount = dashed ? Math.max(1, Math.round(length / 9)) : 0;
          return (
            <View key={`${label}-${rows[index].date}`} style={[
              styles.trendLine,
              {
                backgroundColor: dashed ? 'transparent' : color,
                left: (index + 0.5) * step - length / 2,
                top: (fromY + toY) / 2,
                width: length,
                transform: [{ rotate: `${angle}rad` }],
              },
              dashed && styles.dashedLine,
            ]}>
              {dashed && Array.from({ length: dashCount }, (_, dash) => (
                <View key={dash} style={{ width: length / dashCount * 0.6, height: '100%', backgroundColor: color }} />
              ))}
            </View>
          );
        }))}
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  greeting: {
    flexGrow: 1,
    flexShrink: 1,
  },
  statusRow: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 8,
    paddingHorizontal: 2,
  },
  syncMeta: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    alignItems: 'center',
    gap: 8,
  },
  cards: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    gap: 12,
  },
  todoCard: {
    flexBasis: 150,
    flexGrow: 1,
    minHeight: 124,
    padding: 18,
    borderRadius: Radii.card,
    borderWidth: 1,
    justifyContent: 'space-between',
    gap: 14,
  },
  fullCard: {
    flexBasis: '100%',
  },
  cardTop: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
  },
  cardBottom: {
    gap: 2,
  },
  iconChip: {
    width: 36,
    height: 36,
    borderRadius: Radii.inner,
    alignItems: 'center',
    justifyContent: 'center',
  },
  todoNumber: {
    fontFamily: Fonts.mono,
    fontSize: 28,
    lineHeight: 34,
    fontWeight: '700',
    letterSpacing: -0.6,
  },
  todoLabel: {
    fontWeight: '500',
  },
  writeButton: {
    width: '100%',
  },
  section: {
    gap: 12,
    marginTop: 4,
  },
  sectionHeading: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 2,
    gap: 8,
  },
  utcLabel: {
    fontFamily: Fonts.mono,
    fontSize: 11.5,
  },
  kpiCard: {
    flex: 1,
    minWidth: 0,
    gap: 6,
    padding: 18,
    borderRadius: Radii.card,
    borderWidth: StyleSheet.hairlineWidth,
  },
  kpiNumber: {
    fontFamily: Fonts.mono,
    fontVariant: ['tabular-nums'],
    fontSize: 28,
    lineHeight: 34,
    fontWeight: '700',
  },
  trendCard: {
    minHeight: 56,
    justifyContent: 'center',
    padding: 16,
    gap: 14,
    borderRadius: Radii.card,
    borderWidth: StyleSheet.hairlineWidth,
  },
  trendContent: {
    gap: 8,
    paddingHorizontal: 4,
    paddingBottom: 4,
  },
  legend: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    gap: 12,
  },
  legendItem: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 4,
  },
  legendSwatch: {
    width: 8,
    height: 2,
  },
  legendDash: {
    width: 5,
    height: 2,
  },
  dashedLine: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    gap: 2,
  },
  chart: {
    height: chartHeight,
  },
  trendLine: {
    position: 'absolute',
    height: 2,
  },
  menuCard: {
    flexBasis: '46%',
    flexGrow: 1,
    minHeight: 56,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
    paddingHorizontal: 14,
    paddingVertical: 12,
    borderRadius: Radii.card,
    borderWidth: StyleSheet.hairlineWidth,
  },
  menuTitle: {
    flex: 1,
    minWidth: 0,
  },
  moreButton: {
    minHeight: 52,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 8,
    padding: 10,
    borderRadius: Radii.control,
    borderWidth: StyleSheet.hairlineWidth,
  },
});
