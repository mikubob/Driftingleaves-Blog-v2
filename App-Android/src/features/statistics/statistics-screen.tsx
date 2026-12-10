import { ActionRow } from '@/components/action-row';
import { DateTimePicker } from '@expo/ui/community/datetime-picker';
import { router, useFocusEffect } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useRef, useState } from 'react';
import { ActivityIndicator, StyleSheet, useWindowDimensions, View } from 'react-native';

import {
  readArticleMetrics,
  readProvinceMetrics,
  readRefererMetrics,
  readStatisticsOverview,
  readVisitorTrend,
  readViewTrend,
  type ArticleMetricRow,
  type ProvinceMetricRow,
  type RefererMetricRow,
  type SiteCode,
  type StatisticsOverview,
  type VisitorTrendRow,
  type ViewTrendRow,
} from '@/api/statistics';
import { AdminScreen } from '@/components/admin-screen';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { SegmentedControl } from '@/components/segmented-control';
import { ThemedText } from '@/components/themed-text';
import { DASHBOARD_HREF } from '@/constants/routes';
import { cardShadow, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { isSessionEnded, sessionErrorText } from '@/lib/api-client';
import { canBrowseStatistics, useSession } from '@/session/session';
import { statisticsChartColor } from './statistics-chart-color';
import {
  statisticsDateFromPicker,
  statisticsPickerDate,
  statisticsPeriodLabel,
  utcStatisticsDate,
  validStatisticsRange,
} from './statistics-range';

type PanelState<T> = {
  loading: boolean;
  error: string;
  data: T;
};

const PERIOD_NAMES = { day: '按日', month: '按月', year: '按年' };

type ChartKey = 'views' | 'visitors' | 'articles' | 'provinces' | 'referers';

const OVERVIEW_CARDS: { key: keyof StatisticsOverview; label: string }[] = [
  { key: 'pageViewCount', label: '区间浏览量' },
  { key: 'visitorCount', label: '区间访客数' },
  { key: 'newVisitorCount', label: '区间新访客' },
  { key: 'articleCount', label: '文章总数' },
  { key: 'publishedArticleCount', label: '公开文章' },
  { key: 'commentCount', label: '评论总数' },
  { key: 'messageCount', label: '留言总数' },
  { key: 'pendingCommentCount', label: '待审评论' },
  { key: 'pendingMessageCount', label: '待审留言' },
];

/** 将十进制计数字符串格式化为千分位文本，非法值回退为 0。 */
function formatCount(raw?: string | null): string {
  if (!raw || !/^\d+$/.test(raw)) return '0';
  return raw.replace(/\B(?=(\d{3})+(?!\d))/g, ',');
}

/** 使用 BigInt 计算统计值占最大值的整数百分比，避免大整数精度丢失。 */
function ratioPercent(value: string, max: string): number {
  const v = BigInt(/^\d+$/.test(value) ? value : '0');
  const m = BigInt(/^\d+$/.test(max) ? max : '0');
  if (m <= 0n || v <= 0n) return 0;
  return Number((v * 100n) / m);
}

/** 求一组十进制计数字串中的最大值，以字符串形式返回。 */
function maxBigIntString(values: readonly string[]): string {
  let max = 0n;
  for (const raw of values) {
    const num = BigInt(/^\d+$/.test(raw) ? raw : '0');
    if (num > max) max = num;
  }
  return max.toString();
}

/** 统计报表页面，按站点和 UTC 自然日区间并行加载 6 项指标与趋势图表。 */
export default function StatisticsScreen() {
  const colors = useTheme();
  const { fontScale } = useWindowDimensions();
  const isDark = colors.isDark;
  const { state, restore } = useSession();
  const account = state.phase === 'ready' && canBrowseStatistics(state.account) ? state.account : undefined;
  const generation = account?.generation;

  const [siteCode, setSiteCode] = useState<SiteCode>('');
  const [beginInput, setBeginInput] = useState(() => utcStatisticsDate(-6));
  const [endInput, setEndInput] = useState(() => utcStatisticsDate(0));
  const [activeBegin, setActiveBegin] = useState(() => utcStatisticsDate(-6));
  const [activeEnd, setActiveEnd] = useState(() => utcStatisticsDate(0));
  const [rangeError, setRangeError] = useState('');
  const [dateField, setDateField] = useState<'begin' | 'end' | null>(null);
  const [lastLocalUpdated, setLastLocalUpdated] = useState('');

  // 各图表独立维护“图表 / 数据表”切换状态。
  const [tableView, setTableView] = useState<Record<ChartKey, boolean>>({
    views: false,
    visitors: false,
    articles: false,
    provinces: false,
    referers: false,
  });

  // 6 项报表各自维护状态，失败时可重置查询条件。
  const [overview, setOverview] = useState<PanelState<StatisticsOverview | null>>({
    loading: true,
    error: '',
    data: null,
  });
  const [views, setViews] = useState<PanelState<ViewTrendRow[]>>({ loading: true, error: '', data: [] });
  const [visitors, setVisitors] = useState<PanelState<VisitorTrendRow[]>>({ loading: true, error: '', data: [] });
  const [provinces, setProvinces] = useState<PanelState<ProvinceMetricRow[]>>({ loading: true, error: '', data: [] });
  const [articles, setArticles] = useState<PanelState<ArticleMetricRow[]>>({ loading: true, error: '', data: [] });
  const [referers, setReferers] = useState<PanelState<RefererMetricRow[]>>({ loading: true, error: '', data: [] });
  const [refreshing, setRefreshing] = useState(false);

  // 每次切换条件递增 queryEpoch，丢弃上一次条件的在途响应。
  const queryEpoch = useRef(0);
  const activeQuery = useRef({ begin: utcStatisticsDate(-6), end: utcStatisticsDate(0), siteCode: '' as SiteCode });

  /** 加载核心指标总览卡片数据。 */
  const loadOverview = useCallback(
    async (epoch: number, params: { begin: string; end: string; siteCode: SiteCode }) => {
      if (!generation) return;
      setOverview({ loading: true, error: '', data: null });
      try {
        const data = await readStatisticsOverview(generation, params);
        if (epoch !== queryEpoch.current) return;
        setOverview({ loading: false, error: '', data });
      } catch (failure) {
        if (epoch !== queryEpoch.current) return;
        if (isSessionEnded(failure)) void restore();
        else setOverview((prev) => ({ ...prev, loading: false, error: sessionErrorText(failure, '总览加载失败') }));
      }
    },
    [generation, restore],
  );

  /** 加载区间内按日浏览趋势数据。 */
  const loadViews = useCallback(
    async (epoch: number, params: { begin: string; end: string; siteCode: SiteCode }) => {
      if (!generation) return;
      setViews({ loading: true, error: '', data: [] });
      try {
        const data = await readViewTrend(generation, params);
        if (epoch !== queryEpoch.current) return;
        setViews({ loading: false, error: '', data });
      } catch (failure) {
        if (epoch !== queryEpoch.current) return;
        if (isSessionEnded(failure)) void restore();
        else setViews((prev) => ({ ...prev, loading: false, error: sessionErrorText(failure, '浏览趋势加载失败') }));
      }
    },
    [generation, restore],
  );

  /** 加载区间内每日新访客趋势数据。 */
  const loadVisitors = useCallback(
    async (epoch: number, params: { begin: string; end: string; siteCode: SiteCode }) => {
      if (!generation) return;
      setVisitors({ loading: true, error: '', data: [] });
      try {
        const data = await readVisitorTrend(generation, params);
        if (epoch !== queryEpoch.current) return;
        setVisitors({ loading: false, error: '', data });
      } catch (failure) {
        if (epoch !== queryEpoch.current) return;
        if (isSessionEnded(failure)) void restore();
        else setVisitors((prev) => ({ ...prev, loading: false, error: sessionErrorText(failure, '新访客趋势加载失败') }));
      }
    },
    [generation, restore],
  );

  /** 加载访客省份分布数据。 */
  const loadProvinces = useCallback(
    async (epoch: number, params: { begin: string; end: string; siteCode: SiteCode }) => {
      if (!generation) return;
      setProvinces({ loading: true, error: '', data: [] });
      try {
        const data = await readProvinceMetrics(generation, params);
        if (epoch !== queryEpoch.current) return;
        setProvinces({ loading: false, error: '', data });
      } catch (failure) {
        if (epoch !== queryEpoch.current) return;
        if (isSessionEnded(failure)) void restore();
        else setProvinces((prev) => ({ ...prev, loading: false, error: sessionErrorText(failure, '省份分布加载失败') }));
      }
    },
    [generation, restore],
  );

  /** 加载区间内文章访问排行前 10 条（不按站点筛选）。 */
  const loadArticles = useCallback(
    async (epoch: number, params: { begin: string; end: string }) => {
      if (!generation) return;
      setArticles({ loading: true, error: '', data: [] });
      try {
        // 与 Dashboard.vue 一致：文章排行不传 siteCode，固定 limit=10。
        const data = await readArticleMetrics(generation, { begin: params.begin, end: params.end, limit: 10 });
        if (epoch !== queryEpoch.current) return;
        setArticles({ loading: false, error: '', data });
      } catch (failure) {
        if (epoch !== queryEpoch.current) return;
        if (isSessionEnded(failure)) void restore();
        else setArticles((prev) => ({ ...prev, loading: false, error: sessionErrorText(failure, '文章排行加载失败') }));
      }
    },
    [generation, restore],
  );

  /** 加载访问来源域名排行前 10 条。 */
  const loadReferers = useCallback(
    async (epoch: number, params: { begin: string; end: string; siteCode: SiteCode }) => {
      if (!generation) return;
      setReferers({ loading: true, error: '', data: [] });
      try {
        const data = await readRefererMetrics(generation, { ...params, limit: 10 });
        if (epoch !== queryEpoch.current) return;
        setReferers({ loading: false, error: '', data });
      } catch (failure) {
        if (epoch !== queryEpoch.current) return;
        if (isSessionEnded(failure)) void restore();
        else setReferers((prev) => ({ ...prev, loading: false, error: sessionErrorText(failure, '访问来源排行加载失败') }));
      }
    },
    [generation, restore],
  );

  /** 校验 UTC 日期区间后并行刷新全部 6 项报表，并记录本地刷新时间。 */
  const loadAll = useCallback(
    async (nextBegin: string, nextEnd: string, nextSite: SiteCode, pullRefresh = false) => {
      if (!generation) return;

      // 1. 校验日期格式和区间跨度（不超过 10 年）。
      if (!validStatisticsRange(nextBegin, nextEnd)) {
        setRangeError('请选择有效的开始和结束日期，单次最多查询 10 年');
        return;
      }

      // 2. 更新生效查询条件与请求轮次，并行请求 6 项统计接口。
      setRangeError('');
      setSiteCode(nextSite);
      setActiveBegin(nextBegin);
      setActiveEnd(nextEnd);
      activeQuery.current = { begin: nextBegin, end: nextEnd, siteCode: nextSite };
      const epoch = ++queryEpoch.current;
      if (pullRefresh) setRefreshing(true);

      await Promise.all([
        loadOverview(epoch, activeQuery.current),
        loadViews(epoch, activeQuery.current),
        loadVisitors(epoch, activeQuery.current),
        loadProvinces(epoch, activeQuery.current),
        loadArticles(epoch, { begin: nextBegin, end: nextEnd }),
        loadReferers(epoch, activeQuery.current),
      ]);

      // 3. 若仍为最新轮次，则记录本地刷新时间并结束下拉状态。
      if (epoch === queryEpoch.current) {
        setLastLocalUpdated(new Date().toLocaleTimeString('zh-CN', { hour12: false }));
        setRefreshing(false);
      }
    },
    [generation, loadArticles, loadOverview, loadProvinces, loadReferers, loadVisitors, loadViews],
  );

  useFocusEffect(
    useCallback(() => {
      void loadAll(activeQuery.current.begin, activeQuery.current.end, activeQuery.current.siteCode);
      return () => {
        queryEpoch.current += 1;
      };
    }, [loadAll]),
  );

  /** 切换统计站点并重新加载报表。 */
  function switchSite(next: SiteCode) {
    if (next === activeQuery.current.siteCode) return;
    const { begin, end } = activeQuery.current;
    void loadAll(begin, end, next);
  }

  /** 应用快捷天数区间（含今日）并触发查询。 */
  function applyQuickRange(days: number) {
    const end = utcStatisticsDate(0);
    const begin = utcStatisticsDate(-(days - 1));
    setBeginInput(begin);
    setEndInput(end);
    void loadAll(begin, end, activeQuery.current.siteCode);
  }

  /** 恢复最近七天和全部站点，并重新查询。 */
  function resetQuery() {
    const begin = utcStatisticsDate(-6);
    const end = utcStatisticsDate(0);
    setBeginInput(begin);
    setEndInput(end);
    setDateField(null);
    void loadAll(begin, end, '');
  }

  /** 切换指定报表的图表/数据表展示模式。 */
  function toggleView(key: ChartKey) {
    setTableView((prev) => ({ ...prev, [key]: !prev[key] }));
  }

  if (!account) return null;

  const viewMax = maxBigIntString(views.data.map((r) => r.pageViewCount));
  const visitorMax = maxBigIntString(visitors.data.map((r) => r.newVisitorCount));
  const articleMax = maxBigIntString(articles.data.map((r) => r.pageViewCount));
  const provinceMax = maxBigIntString(provinces.data.map((r) => r.visitorCount));
  const refererMax = maxBigIntString(referers.data.map((r) => r.pageViewCount));

  return (
    <AdminScreen
      title="统计报表"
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
      refreshing={refreshing}
      onRefresh={() => {
        const { begin, end, siteCode } = activeQuery.current;
        void loadAll(begin, end, siteCode, true);
      }}>
      <ThemedText type="small" themeColor="textSecondary">
        UTC 自然日统计{lastLocalUpdated ? ` · 本地刷新 ${lastLocalUpdated}` : ''}
      </ThemedText>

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

      <View
        style={[
          styles.filterCard,
          { backgroundColor: colors.surface, borderColor: colors.hairline },
          cardShadow(isDark),
        ]}>
        <View style={styles.quickRow}>
          <ThemedText type="small" themeColor="textSecondary">
            UTC 统计区间 · 单次最多 10 年
          </ThemedText>
          <ActionRow style={styles.quickBtns}>
            <ActionButton label="近 7 天" variant="secondary" onPress={() => applyQuickRange(7)} />
            <ActionButton label="近 30 天" variant="secondary" onPress={() => applyQuickRange(30)} />
          </ActionRow>
        </View>
        <View style={styles.dateInputs}>
          <ActionButton
            label={beginInput}
            variant="secondary"
            accessibilityLabel={`开始日期 UTC，${beginInput}`}
            onPress={() => setDateField('begin')}
            style={styles.dateButton}
          />
          <ThemedText type="small" themeColor="textMuted">
            至
          </ThemedText>
          <ActionButton
            label={endInput}
            variant="secondary"
            accessibilityLabel={`结束日期 UTC，${endInput}`}
            onPress={() => setDateField('end')}
            style={styles.dateButton}
          />
        </View>
        <ActionButton label="查询" onPress={() => void loadAll(beginInput, endInput, activeQuery.current.siteCode)} />
        {dateField && (
          <DateTimePicker
            key={dateField}
            mode="date"
            value={statisticsPickerDate(dateField === 'begin' ? beginInput : endInput)}
            themeVariant={isDark ? 'dark' : 'light'}
            positiveButton={{ label: '确定' }}
            negativeButton={{ label: '取消' }}
            onDismiss={() => setDateField(null)}
            onValueChange={(_, date) => {
              const value = statisticsDateFromPicker(date);
              if (dateField === 'begin') setBeginInput(value);
              else setEndInput(value);
              setRangeError('');
              setDateField(null);
            }}
          />
        )}
        {rangeError ? (
          <View style={styles.panelError}>
            <ThemedText type="small" style={{ color: colors.danger }}>{rangeError}</ThemedText>
            <ActionButton label="重置查询条件" variant="secondary" onPress={resetQuery} />
          </View>
        ) : null}
      </View>

      {/* 1. 总览卡片 */}
      <View style={[styles.panel, { backgroundColor: colors.surface, borderColor: colors.hairline }, cardShadow(isDark)]}>
        <View style={styles.panelHeader}>
          <ThemedText type="smallBold">核心指标总览</ThemedText>
          <ThemedText type="small" themeColor="textMuted">
            {activeBegin} ~ {activeEnd} (UTC)
          </ThemedText>
        </View>
        {overview.loading ? (
          <ActivityIndicator color={colors.text} style={styles.loader} />
        ) : overview.error ? (
          <View style={styles.panelError}>
            <ThemedText type="small" style={{ color: colors.danger }}>
              {overview.error}
            </ThemedText>
            <ActionButton
              label="重置查询条件"
              variant="secondary"
              onPress={resetQuery}
            />
          </View>
        ) : (
          <View style={styles.metricsGrid}>
            {OVERVIEW_CARDS.map((card) => (
              <View
                key={card.key}
                style={[styles.metricCell, { backgroundColor: colors.backgroundElement }]}>
                <ThemedText type="small" themeColor="textSecondary">
                  {card.label}
                </ThemedText>
                <ThemedText type="subtitle">{formatCount(overview.data?.[card.key])}</ThemedText>
              </View>
            ))}
          </View>
        )}
      </View>

      {/* 2. 浏览趋势 */}
      <View style={[styles.panel, { backgroundColor: colors.surface, borderColor: colors.hairline }, cardShadow(isDark)]}>
        <View style={styles.panelHeader}>
          <ThemedText type="smallBold">浏览趋势 · {PERIOD_NAMES[views.data[0]?.granularity ?? 'day']}</ThemedText>
          {views.data.length > 0 ? (
            <ActionButton
              label={tableView.views ? '查看图表' : '查看数据表'}
              variant="ghost"
              onPress={() => toggleView('views')}
            />
          ) : null}
        </View>
        {views.loading ? (
          <ActivityIndicator color={colors.text} style={styles.loader} />
        ) : views.error ? (
          <View style={styles.panelError}>
            <ThemedText type="small" style={{ color: colors.danger }}>
              {views.error}
            </ThemedText>
            <ActionButton
              label="重置查询条件"
              variant="secondary"
              onPress={resetQuery}
            />
          </View>
        ) : views.data.length === 0 ? (
          <ThemedText type="small" themeColor="textMuted">
            暂无浏览趋势数据
          </ThemedText>
        ) : tableView.views ? (
          <View style={styles.table}>
            <View style={[styles.tableRow, styles.tableHead, { borderBottomColor: colors.hairline }]}>
              <ThemedText type="small" themeColor="textMuted" style={styles.colDate}>
                UTC 日期
              </ThemedText>
              <ThemedText type="small" themeColor="textMuted" style={styles.colNum}>
                浏览量
              </ThemedText>
              <ThemedText type="small" themeColor="textMuted" style={styles.colNum}>
                访客数
              </ThemedText>
            </View>
            {views.data.map((row) => (
              <View key={statisticsPeriodLabel(row)} style={[styles.tableRow, { borderBottomColor: colors.hairline }]}>
                <ThemedText type="small" style={styles.colDate}>
                  {statisticsPeriodLabel(row)}
                </ThemedText>
                <ThemedText type="small" style={styles.colNum}>
                  {formatCount(row.pageViewCount)}
                </ThemedText>
                <ThemedText type="small" style={styles.colNum}>
                  {formatCount(row.visitorCount)}
                </ThemedText>
              </View>
            ))}
          </View>
        ) : (
          <View style={styles.barList}>
            {views.data.map((row, index) => (
              <View key={statisticsPeriodLabel(row)} style={styles.barRow}>
                <ThemedText type="small" themeColor="textSecondary" style={[styles.barDate, { width: 64 * Math.max(1, fontScale) }]}>
                  {statisticsPeriodLabel(row, true)}
                </ThemedText>
                <View style={[styles.barTrack, { backgroundColor: colors.backgroundElement }]}>
                  <View
                    style={[
                      styles.barFill,
                      {
                        width: `${Math.max(ratioPercent(row.pageViewCount, viewMax), row.pageViewCount === '0' ? 0 : 4)}%`,
                        backgroundColor: statisticsChartColor(index, views.data.length, isDark),
                      },
                    ]}
                  />
                </View>
                <ThemedText type="small" style={styles.barValue}>
                  {formatCount(row.pageViewCount)}
                </ThemedText>
              </View>
            ))}
          </View>
        )}
      </View>

      {/* 3. 新访客趋势 */}
      <View style={[styles.panel, { backgroundColor: colors.surface, borderColor: colors.hairline }, cardShadow(isDark)]}>
        <View style={styles.panelHeader}>
          <ThemedText type="smallBold">新访客趋势 · {PERIOD_NAMES[visitors.data[0]?.granularity ?? 'day']}</ThemedText>
          {visitors.data.length > 0 ? (
            <ActionButton
              label={tableView.visitors ? '查看图表' : '查看数据表'}
              variant="ghost"
              onPress={() => toggleView('visitors')}
            />
          ) : null}
        </View>
        {visitors.loading ? (
          <ActivityIndicator color={colors.text} style={styles.loader} />
        ) : visitors.error ? (
          <View style={styles.panelError}>
            <ThemedText type="small" style={{ color: colors.danger }}>
              {visitors.error}
            </ThemedText>
            <ActionButton
              label="重置查询条件"
              variant="secondary"
              onPress={resetQuery}
            />
          </View>
        ) : visitors.data.length === 0 ? (
          <ThemedText type="small" themeColor="textMuted">
            暂无新访客数据
          </ThemedText>
        ) : tableView.visitors ? (
          <View style={styles.table}>
            <View style={[styles.tableRow, styles.tableHead, { borderBottomColor: colors.hairline }]}>
              <ThemedText type="small" themeColor="textMuted" style={styles.colDate}>
                UTC 日期
              </ThemedText>
              <ThemedText type="small" themeColor="textMuted" style={styles.colNum}>
                新访客
              </ThemedText>
              <ThemedText type="small" themeColor="textMuted" style={styles.colNum}>
                累计新增
              </ThemedText>
            </View>
            {visitors.data.map((row) => (
              <View key={statisticsPeriodLabel(row)} style={[styles.tableRow, { borderBottomColor: colors.hairline }]}>
                <ThemedText type="small" style={styles.colDate}>
                  {statisticsPeriodLabel(row)}
                </ThemedText>
                <ThemedText type="small" style={styles.colNum}>
                  {formatCount(row.newVisitorCount)}
                </ThemedText>
                <ThemedText type="small" style={styles.colNum}>
                  {formatCount(row.cumulativeNewVisitorCount)}
                </ThemedText>
              </View>
            ))}
          </View>
        ) : (
          <View style={styles.barList}>
            {visitors.data.map((row, index) => (
              <View key={statisticsPeriodLabel(row)} style={styles.barRow}>
                <ThemedText type="small" themeColor="textSecondary" style={[styles.barDate, { width: 64 * Math.max(1, fontScale) }]}>
                  {statisticsPeriodLabel(row, true)}
                </ThemedText>
                <View style={[styles.barTrack, { backgroundColor: colors.backgroundElement }]}>
                  <View
                    style={[
                      styles.barFill,
                      {
                        width: `${Math.max(ratioPercent(row.newVisitorCount, visitorMax), row.newVisitorCount === '0' ? 0 : 4)}%`,
                        backgroundColor: statisticsChartColor(index, visitors.data.length, isDark),
                      },
                    ]}
                  />
                </View>
                <ThemedText type="small" style={styles.barValue}>
                  {formatCount(row.newVisitorCount)}
                </ThemedText>
              </View>
            ))}
          </View>
        )}
      </View>

      {/* 4. 文章访问排行（不按站点筛选，仅区间内全部博客文章） */}
      <View style={[styles.panel, { backgroundColor: colors.surface, borderColor: colors.hairline }, cardShadow(isDark)]}>
        <View style={styles.panelHeader}>
          <View style={styles.panelTitleGroup}>
            <ThemedText type="smallBold">文章访问排行</ThemedText>
            <ThemedText type="small" themeColor="textMuted">
              区间内 · 全部博客文章
            </ThemedText>
          </View>
          {articles.data.length > 0 ? (
            <ActionButton
              label={tableView.articles ? '查看图表' : '查看数据表'}
              variant="ghost"
              onPress={() => toggleView('articles')}
            />
          ) : null}
        </View>
        {articles.loading ? (
          <ActivityIndicator color={colors.text} style={styles.loader} />
        ) : articles.error ? (
          <View style={styles.panelError}>
            <ThemedText type="small" style={{ color: colors.danger }}>
              {articles.error}
            </ThemedText>
            <ActionButton
              label="重置查询条件"
              variant="secondary"
              onPress={resetQuery}
            />
          </View>
        ) : articles.data.length === 0 ? (
          <ThemedText type="small" themeColor="textMuted">
            暂无文章访问数据
          </ThemedText>
        ) : tableView.articles ? (
          <View style={styles.table}>
            <View style={[styles.tableRow, styles.tableHead, { borderBottomColor: colors.hairline }]}>
              <ThemedText type="small" themeColor="textMuted" style={styles.colRank}>
                #
              </ThemedText>
              <ThemedText type="small" themeColor="textMuted" style={styles.colLabel}>
                文章标题
              </ThemedText>
              <ThemedText type="small" themeColor="textMuted" style={styles.colNum}>
                浏览量
              </ThemedText>
            </View>
            {articles.data.map((row, idx) => (
              <View key={row.articleId} style={[styles.tableRow, { borderBottomColor: colors.hairline }]}>
                <ThemedText type="small" themeColor="textMuted" style={styles.colRank}>
                  {idx + 1}
                </ThemedText>
                <ThemedText type="small" numberOfLines={1} style={styles.colLabel}>
                  {row.title}
                </ThemedText>
                <ThemedText type="small" style={styles.colNum}>
                  {formatCount(row.pageViewCount)}
                </ThemedText>
              </View>
            ))}
          </View>
        ) : (
          <View style={styles.rankList}>
            {articles.data.map((row, idx) => (
              <View key={row.articleId} style={styles.rankItem}>
                <View style={styles.rankTop}>
                  <ThemedText type="small" numberOfLines={1} style={styles.rankTitle}>
                    {idx + 1}. {row.title}
                  </ThemedText>
                  <ThemedText type="small" themeColor="textSecondary">
                    {formatCount(row.pageViewCount)}
                  </ThemedText>
                </View>
                <View style={[styles.barTrack, { backgroundColor: colors.backgroundElement }]}>
                  <View
                    style={[
                      styles.barFill,
                      {
                        width: `${Math.max(ratioPercent(row.pageViewCount, articleMax), 4)}%`,
                        backgroundColor: statisticsChartColor(idx, articles.data.length, isDark),
                      },
                    ]}
                  />
                </View>
              </View>
            ))}
          </View>
        )}
      </View>

      {/* 5. 访客省份分布 */}
      <View style={[styles.panel, { backgroundColor: colors.surface, borderColor: colors.hairline }, cardShadow(isDark)]}>
        <View style={styles.panelHeader}>
          <ThemedText type="smallBold">访客省份分布</ThemedText>
          {provinces.data.length > 0 ? (
            <ActionButton
              label={tableView.provinces ? '查看图表' : '查看数据表'}
              variant="ghost"
              onPress={() => toggleView('provinces')}
            />
          ) : null}
        </View>
        {provinces.loading ? (
          <ActivityIndicator color={colors.text} style={styles.loader} />
        ) : provinces.error ? (
          <View style={styles.panelError}>
            <ThemedText type="small" style={{ color: colors.danger }}>
              {provinces.error}
            </ThemedText>
            <ActionButton
              label="重置查询条件"
              variant="secondary"
              onPress={resetQuery}
            />
          </View>
        ) : provinces.data.length === 0 ? (
          <ThemedText type="small" themeColor="textMuted">
            暂无地域数据
          </ThemedText>
        ) : tableView.provinces ? (
          <View style={styles.table}>
            <View style={[styles.tableRow, styles.tableHead, { borderBottomColor: colors.hairline }]}>
              <ThemedText type="small" themeColor="textMuted" style={styles.colLabel}>
                省份
              </ThemedText>
              <ThemedText type="small" themeColor="textMuted" style={styles.colNum}>
                访客数
              </ThemedText>
            </View>
            {provinces.data.map((row) => (
              <View key={row.province || 'unknown'} style={[styles.tableRow, { borderBottomColor: colors.hairline }]}>
                <ThemedText type="small" style={styles.colLabel}>
                  {row.province || '未知'}
                </ThemedText>
                <ThemedText type="small" style={styles.colNum}>
                  {formatCount(row.visitorCount)}
                </ThemedText>
              </View>
            ))}
          </View>
        ) : (
          <View style={styles.barList}>
            {provinces.data.map((row, index) => (
              <View key={row.province || 'unknown'} style={styles.barRow}>
                <ThemedText type="small" numberOfLines={1} style={styles.barProvince}>
                  {row.province || '未知'}
                </ThemedText>
                <View style={[styles.barTrack, { backgroundColor: colors.backgroundElement }]}>
                  <View
                    style={[
                      styles.barFill,
                      {
                        width: `${Math.max(ratioPercent(row.visitorCount, provinceMax), 4)}%`,
                        backgroundColor: statisticsChartColor(index, provinces.data.length, isDark),
                      },
                    ]}
                  />
                </View>
                <ThemedText type="small" style={styles.barValue}>
                  {formatCount(row.visitorCount)}
                </ThemedText>
              </View>
            ))}
          </View>
        )}
      </View>

      {/* 6. 访问来源排行 */}
      <View style={[styles.panel, { backgroundColor: colors.surface, borderColor: colors.hairline }, cardShadow(isDark)]}>
        <View style={styles.panelHeader}>
          <ThemedText type="smallBold">访问来源排行</ThemedText>
          {referers.data.length > 0 ? (
            <ActionButton
              label={tableView.referers ? '查看图表' : '查看数据表'}
              variant="ghost"
              onPress={() => toggleView('referers')}
            />
          ) : null}
        </View>
        {referers.loading ? (
          <ActivityIndicator color={colors.text} style={styles.loader} />
        ) : referers.error ? (
          <View style={styles.panelError}>
            <ThemedText type="small" style={{ color: colors.danger }}>
              {referers.error}
            </ThemedText>
            <ActionButton
              label="重置查询条件"
              variant="secondary"
              onPress={resetQuery}
            />
          </View>
        ) : referers.data.length === 0 ? (
          <ThemedText type="small" themeColor="textMuted">
            暂无来源数据
          </ThemedText>
        ) : tableView.referers ? (
          <View style={styles.table}>
            <View style={[styles.tableRow, styles.tableHead, { borderBottomColor: colors.hairline }]}>
              <ThemedText type="small" themeColor="textMuted" style={styles.colLabel}>
                来源域名
              </ThemedText>
              <ThemedText type="small" themeColor="textMuted" style={styles.colNum}>
                浏览量
              </ThemedText>
              <ThemedText type="small" themeColor="textMuted" style={styles.colNum}>
                访客数
              </ThemedText>
            </View>
            {referers.data.map((row) => (
              <View key={row.source || 'direct'} style={[styles.tableRow, { borderBottomColor: colors.hairline }]}>
                <ThemedText type="small" numberOfLines={1} style={styles.colLabel}>
                  {row.source || '直接访问'}
                </ThemedText>
                <ThemedText type="small" style={styles.colNum}>
                  {formatCount(row.pageViewCount)}
                </ThemedText>
                <ThemedText type="small" style={styles.colNum}>
                  {formatCount(row.visitorCount)}
                </ThemedText>
              </View>
            ))}
          </View>
        ) : (
          <View style={styles.rankList}>
            {referers.data.map((row, idx) => (
              <View key={row.source || 'direct'} style={styles.rankItem}>
                <View style={styles.rankTop}>
                  <ThemedText type="small" numberOfLines={1} style={styles.rankTitle}>
                    {idx + 1}. {row.source || '直接访问'}
                  </ThemedText>
                  <ThemedText type="small" themeColor="textSecondary">
                    PV {formatCount(row.pageViewCount)} / UV {formatCount(row.visitorCount)}
                  </ThemedText>
                </View>
                <View style={[styles.barTrack, { backgroundColor: colors.backgroundElement }]}>
                  <View
                    style={[
                      styles.barFill,
                      {
                        width: `${Math.max(ratioPercent(row.pageViewCount, refererMax), 4)}%`,
                        backgroundColor: statisticsChartColor(idx, referers.data.length, isDark),
                      },
                    ]}
                  />
                </View>
              </View>
            ))}
          </View>
        )}
      </View>
    </AdminScreen>
  );
}

const styles = StyleSheet.create({
  backBtn: { width: 48, height: 48, alignItems: 'center', justifyContent: 'center', borderRadius: Radii.control },
  filterCard: { borderRadius: Radii.card, borderWidth: 1, padding: 14, gap: 10 },
  quickRow: { gap: 8 },
  quickBtns: { gap: 8 },
  dateInputs: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  dateButton: { flex: 1, minWidth: 0, paddingHorizontal: 6 },
  panel: { borderRadius: Radii.card, borderWidth: 1, padding: 14, gap: 12 },
  panelHeader: { flexDirection: 'row', flexWrap: 'wrap', alignItems: 'center', justifyContent: 'space-between', gap: 8 },
  panelTitleGroup: { gap: 2 },
  loader: { paddingVertical: 16 },
  panelError: { gap: 10 },
  metricsGrid: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  metricCell: { width: '31%', borderRadius: Radii.control, padding: 10, gap: 4 },
  table: { gap: 2 },
  tableRow: { flexDirection: 'row', alignItems: 'center', paddingVertical: 7, borderBottomWidth: StyleSheet.hairlineWidth, gap: 6 },
  tableHead: { paddingTop: 2 },
  colDate: { flex: 1.2 },
  colRank: { width: 24 },
  colLabel: { flex: 1.6 },
  colNum: { width: 68, textAlign: 'right' },
  barList: { gap: 8 },
  barRow: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  barDate: { width: 44 },
  barProvince: { width: 64 },
  barTrack: { flex: 1, height: 10, borderRadius: 5, overflow: 'hidden' },
  barFill: { height: '100%', borderRadius: 5 },
  barValue: { width: 52, textAlign: 'right' },
  rankList: { gap: 10 },
  rankItem: { gap: 4 },
  rankTop: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 8 },
  rankTitle: { flex: 1 },
});
