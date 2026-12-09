import { router } from 'expo-router';
import { SymbolView, type SymbolViewProps } from 'expo-symbols';
import { StyleSheet, useColorScheme, View } from 'react-native';

import { AdminBadge } from '@/components/admin-badge';
import { AdminScreen } from '@/components/admin-screen';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ResourceErrorCard } from '@/components/resource-state-view';
import { RollingNumber } from '@/components/rolling-number';
import { SkeletonBox } from '@/components/skeleton';
import { ThemedText } from '@/components/themed-text';
import { ToolbarButton } from '@/components/toolbar-button';
import { reviewQueues } from '@/constants/review-queues';
import { CATEGORIES_HREF, managePageHref } from '@/constants/routes';
import { cardShadow, Fonts, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import type { PageComponentKey } from '@/session/navigation';
import {
  canBrowseArticles,
  canBrowseReview,
  canBrowseStatistics,
  getVisibleMenuGroups,
  useSession,
} from '@/session/session';

/** 按登记组件跳转对应入口：文章与审核复用已有页签，避免双入口双状态。 */
function openManagementPage(component: PageComponentKey) {
  if (component === 'content/article/index') {
    router.navigate('/articles');
    return;
  }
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

/** 工作台首页：承接 Web 看板问候与语义色，聚焦待审入口、写作快捷与今日访问。 */
export default function DashboardScreen() {
  const colors = useTheme();
  const isDark = useColorScheme() === 'dark';
  const { state, summary, refreshing, refreshSummary } = useSession();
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
  const syncedTime = summary?.lastSuccessAt ? `${summary.lastSuccessAt.slice(11, 19)} UTC` : undefined;
  const canCreateArticle =
    canBrowseArticles(account) && account.capabilities.permissionCodes.includes('blog:article:create');
  const canViewStatistics = canBrowseStatistics(account);
  const menuGroups = getVisibleMenuGroups(account);
  const groupColors = {
    content: { foreground: colors.info, background: colors.infoSoft },
    site: { foreground: colors.message, background: colors.messageSoft },
    statistics: { foreground: colors.comment, background: colors.commentSoft },
    system: { foreground: colors.privateText, background: colors.privateSoft },
  };

  const refreshButton = (
    <ToolbarButton
      icon="refresh"
      label="刷新摘要"
      loading={updating}
      onPress={() => void refreshSummary()}
    />
  );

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
      accessory={refreshButton}
      refreshing={refreshing}
      onRefresh={() => void refreshSummary()}>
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
          onRetry={() => void refreshSummary()}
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
              tintColor={colors.textOnPrimary}
              accessible={false}
            />
          }
          style={styles.writeButton}
        />
      )}

      {summary?.pageViewCount !== undefined && (
        <View style={styles.section}>
          <View style={styles.sectionHeading}>
            <ThemedText accessibilityRole="header" type="smallBold" themeColor="textSecondary">
              今日访问
            </ThemedText>
            {summary.statisticsDate && (
              <ThemedText type="code" themeColor="textMuted" style={styles.utcLabel}>
                {summary.statisticsDate} UTC
              </ThemedText>
            )}
          </View>
          <PressableScale
            accessibilityRole={canViewStatistics ? 'button' : undefined}
            accessibilityLabel={canViewStatistics ? `今日浏览 ${summary.pageViewCount}，查看统计报表` : undefined}
            disabled={!canViewStatistics}
            dimWhenDisabled={false}
            onPress={() => router.push('/statistics')}
            style={[
              styles.kpiCard,
              { backgroundColor: colors.surface, borderColor: colors.hairline },
              cardShadow(isDark),
            ]}>
            <View style={[styles.iconChip, { backgroundColor: colors.infoSoft }]}>
              <SymbolView
                name={{ ios: 'chart.bar', android: 'bar_chart' }}
                size={19}
                tintColor={colors.info}
                accessible={false}
              />
            </View>
            <View style={styles.kpiBody}>
              <ThemedText type="caption" themeColor="textSecondary">
                今日浏览
              </ThemedText>
              <RollingNumber value={summary.pageViewCount} style={styles.kpiNumber} />
            </View>
            {canViewStatistics && (
              <SymbolView
                name={{ ios: 'chevron.right', android: 'chevron_right' }}
                size={16}
                tintColor={colors.textMuted}
                accessible={false}
              />
            )}
          </PressableScale>
        </View>
      )}

      {menuGroups.length > 0 && (
        <View style={styles.section}>
          <View style={styles.sectionHeading}>
            <ThemedText accessibilityRole="header" type="smallBold" themeColor="textSecondary">
              全部管理
            </ThemedText>
          </View>
          <View style={styles.groupList}>
            {menuGroups.map((group) => (
              <View key={group.key} style={styles.groupBlock}>
                <ThemedText accessibilityRole="header" type="caption" themeColor="textSecondary" style={styles.groupLabel}>
                  {group.title}
                </ThemedText>
                <View
                  style={[
                    styles.groupCard,
                    { backgroundColor: colors.surface, borderColor: colors.hairline },
                    cardShadow(isDark),
                  ]}>
                  {group.items.map((item, index) => (
                    <View key={item.component}>
                      {index > 0 && <View style={[styles.menuDivider, { backgroundColor: colors.hairline }]} />}
                      <PressableScale
                        accessibilityRole="button"
                        accessibilityLabel={item.title}
                        pressedScale={0.98}
                        reboundScale={1}
                        onPress={() => openManagementPage(item.component)}
                        style={styles.menuRow}>
                        <View style={[styles.menuIconWrap, { backgroundColor: groupColors[group.key].background }]}>
                          <SymbolView
                            name={item.entry.icon as SymbolViewProps['name']}
                            size={16}
                            tintColor={groupColors[group.key].foreground}
                            accessible={false}
                          />
                        </View>
                        <ThemedText style={styles.menuTitle}>
                          {item.title}
                        </ThemedText>
                        <SymbolView
                          name={{ ios: 'chevron.right', android: 'chevron_right' }}
                          size={15}
                          tintColor={colors.textMuted}
                          accessible={false}
                        />
                      </PressableScale>
                    </View>
                  ))}
                </View>
              </View>
            ))}
          </View>
        </View>
      )}
    </AdminScreen>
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
    gap: 10,
  },
  todoCard: {
    flexBasis: 150,
    flexGrow: 1,
    minHeight: 112,
    padding: 16,
    borderRadius: Radii.card,
    borderWidth: 1,
    justifyContent: 'space-between',
    gap: 12,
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
    gap: 10,
    marginTop: 2,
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
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    padding: 16,
    borderRadius: Radii.card,
    borderWidth: 1,
  },
  kpiBody: {
    flex: 1,
    gap: 2,
  },
  kpiNumber: {
    fontFamily: Fonts.mono,
    fontSize: 24,
    lineHeight: 30,
    fontWeight: '700',
    letterSpacing: -0.5,
  },
  groupList: {
    gap: 12,
  },
  groupBlock: {
    gap: 6,
  },
  groupLabel: {
    paddingHorizontal: 4,
    fontWeight: '600',
  },
  groupCard: {
    borderRadius: Radii.card,
    borderWidth: 1,
    overflow: 'hidden',
  },
  menuDivider: {
    height: StyleSheet.hairlineWidth,
    marginLeft: 60,
  },
  menuRow: {
    minHeight: 52,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    paddingHorizontal: 16,
    paddingVertical: 12,
  },
  menuIconWrap: {
    width: 32,
    height: 32,
    borderRadius: Radii.inner,
    alignItems: 'center',
    justifyContent: 'center',
  },
  menuTitle: {
    flex: 1,
    minWidth: 0,
    fontSize: 15,
    fontWeight: '500',
  },
});
