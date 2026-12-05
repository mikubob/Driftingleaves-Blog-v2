import { Image } from 'expo-image';
import { Redirect, router, useLocalSearchParams } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useEffect, useEffectEvent, useRef, useState } from 'react';
import { StyleSheet, useColorScheme, View } from 'react-native';

import { readReviewPage, type ReviewItem, type ReviewPage } from '@/api/review';
import { AdminBadge } from '@/components/admin-badge';
import { AdminScreen } from '@/components/admin-screen';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { SegmentedControl } from '@/components/segmented-control';
import { SkeletonBox } from '@/components/skeleton';
import { ThemedText } from '@/components/themed-text';
import { reviewQueues } from '@/constants/review-queues';
import { DASHBOARD_HREF } from '@/constants/routes';
import { cardShadow, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { SessionError, sessionErrorText } from '@/lib/api-client';
import { canBrowseReview, useSession } from '@/session/session';

export default function ReviewScreen() {
  const { queue } = useLocalSearchParams<{ queue?: string }>();
  const { state } = useSession();
  if (state.phase !== 'ready') return null;
  const queues = reviewQueues.filter((item) => canBrowseReview(state.account, item.queue));
  const current = queue === undefined ? queues[0] : queues.find((item) => item.queue === queue);

  if (!current) {
    return <Redirect href={DASHBOARD_HREF} />;
  }

  return (
    <QueueScreen
      key={`${state.account.generation}:${current.queue}`}
      current={current}
      queues={queues}
      generation={state.account.generation}
    />
  );
}

type Queue = (typeof reviewQueues)[number];
type LoadedPage = ReviewPage & { records: ReviewItem[] };

function QueueScreen({ current, queues, generation }: { current: Queue; queues: Queue[]; generation: string }) {
  const colors = useTheme();
  const isDark = useColorScheme() === 'dark';
  const { restore, reviewChanges, summary } = useSession();
  const change = reviewChanges[current.queue];
  const [loaded, setLoaded] = useState<LoadedPage>();
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<string>();
  const requests = useRef({ attempt: 0, inFlight: false });

  async function load(page: number, pullRefresh = false) {
    const request = requests.current;
    if (request.inFlight) return;
    request.inFlight = true;
    const attempt = ++request.attempt;
    setLoading(true);
    if (pullRefresh) setRefreshing(true);
    setError(undefined);
    try {
      let data = await readReviewPage(generation, current.queue, page);
      const scopeChanged = loaded && (loaded.scope !== data.scope || loaded.canReview !== data.canReview);
      if (attempt !== request.attempt) return;
      if (scopeChanged && page > 1) {
        setLoaded(undefined);
        data = await readReviewPage(generation, current.queue, 1);
      }
      if (attempt !== request.attempt) return;
      const records = new Map<string, ReviewItem>();
      if (data.items.page > 1) {
        loaded?.records.forEach((item) => records.set(item.id, item));
      }
      data.items.records.forEach((item) => records.set(item.id, item));
      setLoaded({ ...data, records: [...records.values()] });
    } catch (failure) {
      if (attempt !== request.attempt) return;
      if (failure instanceof SessionError) {
        if (failure.code === 'FORBIDDEN') setLoaded(undefined);
        if (['UNAUTHENTICATED', 'ACCOUNT_DISABLED', 'SESSION_ACCOUNT_CHANGED'].includes(failure.code)) {
          await restore();
          return;
        }
      }
      setError(sessionErrorText(failure, page === 1 ? '队列加载失败' : '下一页加载失败'));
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
  }, [change]);

  const nextPage = (loaded?.items.page ?? 0) + 1;
  const hasNext = loaded && nextPage <= Number(loaded.items.totalPages) && nextPage <= 100000;

  const summaryCounts: Record<Queue['queue'], string | undefined> = {
    comments: summary?.pendingCommentCount,
    messages: summary?.pendingMessageCount,
  };

  return (
    <AdminScreen
      title="审核"
      accessory={
        loaded && (
          <AdminBadge
            label={(loaded.scope === 'SELF' ? '我的文章' : '全部') + (loaded.canReview ? '' : ' · 只读')}
            pill
          />
        )
      }
      refreshing={refreshing}
      onRefresh={() => void load(1, true)}>
      <SegmentedControl
        value={current.queue}
        onChange={(queue) => router.setParams({ queue })}
        options={queues.map((item) => ({
          value: item.queue,
          label: item.label,
          accessibilityLabel: item.label,
          count:
            item.queue === current.queue && loaded
              ? loaded.items.total
              : summaryCounts[item.queue],
        }))}
      />

      {loading && !loaded && (
        <View style={styles.listStack} accessibilityLabel="正在加载">
          {[0, 1, 2].map((index) => (
            <View
              key={index}
              style={[
                styles.card,
                { backgroundColor: colors.surface, borderColor: colors.hairline },
                cardShadow(isDark),
              ]}>
              <View style={styles.meta}>
                <SkeletonBox width={36} height={36} radius={18} />
                <View style={styles.skeletonAuthor}>
                  <SkeletonBox width={96} height={14} radius={6} />
                  <SkeletonBox width={132} height={11} radius={5} />
                </View>
                <SkeletonBox width={46} height={22} radius={7} />
              </View>
              <SkeletonBox width="100%" height={14} radius={6} />
              <SkeletonBox width="72%" height={14} radius={6} />
            </View>
          ))}
        </View>
      )}

      {loaded && (
        <View style={styles.listStack}>
          <View style={styles.sectionHeader}>
            <View style={styles.sectionTitleGroup}>
              <ThemedText accessibilityRole="header" type="smallBold" themeColor="textSecondary">
                {current.title}
              </ThemedText>
              <AdminBadge label="待审" tone="pending" dot pill />
            </View>
            <ThemedText type="caption" themeColor="textMuted" style={styles.countCaption}>
              共 {loaded.items.total} 条
            </ThemedText>
          </View>
          {loaded.records.map((item) => (
            <ReviewCard key={item.id} item={item} queue={current.queue} />
          ))}
          {loaded.records.length === 0 && (
            <View
              style={[
                styles.emptyCard,
                { backgroundColor: colors.surface, borderColor: colors.hairline },
              ]}>
              <View style={[styles.emptyIcon, { backgroundColor: colors.backgroundElement }]}>
                <SymbolView
                  name={{ ios: 'checkmark.circle', android: 'check_circle' }}
                  size={24}
                  tintColor={colors.textMuted}
                  accessible={false}
                />
              </View>
              <ThemedText type="small" themeColor="textSecondary" style={styles.emptyText}>
                暂无{current.title}
              </ThemedText>
            </View>
          )}
        </View>
      )}

      {error && (
        <View
          style={[
            styles.errorBox,
            { backgroundColor: colors.dangerSoft, borderColor: colors.dangerBorder },
          ]}>
          <ThemedText accessibilityRole="alert" type="small" themeColor="danger">
            {error}
          </ThemedText>
        </View>
      )}

      {(error || hasNext) && (
        <ActionButton
          label={error ? '重试' : '加载更多'}
          variant="secondary"
          loading={loading}
          disabled={loading}
          onPress={() => void load(error && !loaded ? 1 : nextPage)}
        />
      )}
    </AdminScreen>
  );
}

function ReviewCard({ item, queue }: { item: ReviewItem; queue: Queue['queue'] }) {
  const colors = useTheme();
  const isDark = useColorScheme() === 'dark';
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

const styles = StyleSheet.create({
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
  skeletonAuthor: {
    flex: 1,
    gap: 6,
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
  emptyCard: {
    borderRadius: Radii.card,
    borderWidth: 1,
    paddingVertical: 34,
    paddingHorizontal: 20,
    alignItems: 'center',
    gap: 10,
  },
  emptyIcon: {
    width: 44,
    height: 44,
    borderRadius: 22,
    alignItems: 'center',
    justifyContent: 'center',
  },
  emptyText: {
    textAlign: 'center',
  },
  errorBox: {
    borderRadius: Radii.control,
    borderWidth: 1,
    paddingHorizontal: 14,
    paddingVertical: 11,
  },
});
