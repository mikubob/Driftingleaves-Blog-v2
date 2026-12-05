import { router, useFocusEffect } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useRef, useState } from 'react';
import { Pressable, ScrollView, StyleSheet, TextInput, useColorScheme, View } from 'react-native';

import { readArticles, type ArticleRow, type ArticleStatus } from '@/api/article';
import { AdminBadge } from '@/components/admin-badge';
import { AdminScreen } from '@/components/admin-screen';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { SkeletonBox } from '@/components/skeleton';
import { ThemedText } from '@/components/themed-text';
import { cardShadow, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { isSessionEnded, sessionErrorText } from '@/lib/api-client';
import { canBrowseArticles, useSession } from '@/session/session';

const statusLabels = ['草稿', '已发布', '已下架'] as const;
const filters = [null, 0, 1, 2] as const;
const statusTones = ['pending', 'success', 'neutral'] as const;

export default function ArticlesScreen() {
  const colors = useTheme();
  const isDark = useColorScheme() === 'dark';
  const { state, restore } = useSession();
  const account = state.phase === 'ready' && canBrowseArticles(state.account) ? state.account : undefined;
  const generation = account?.generation;
  const [status, setStatus] = useState<ArticleStatus | null>(null);
  const [search, setSearch] = useState('');
  const [searchFocused, setSearchFocused] = useState(false);
  const [keyword, setKeyword] = useState('');
  const [rows, setRows] = useState<ArticleRow[]>([]);
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState('');
  const requestNumber = useRef(0);
  const paging = useRef(false);

  const load = useCallback(
    async (nextPage: number, pullRefresh = false) => {
      if (!generation || paging.current) return;
      paging.current = true;
      const number = ++requestNumber.current;
      setLoading(true);
      if (pullRefresh) setRefreshing(true);
      setError('');
      if (nextPage === 1 && !pullRefresh) {
        setPage(0);
        setTotalPages(0);
        setRows([]);
      }
      try {
        const result = await readArticles(generation, nextPage, status, keyword);
        if (number !== requestNumber.current) return;
        setRows((current) => (nextPage === 1 ? result.records : [...current, ...result.records]));
        setPage(nextPage);
        setTotalPages(Number(result.totalPages));
      } catch (failure) {
        if (number !== requestNumber.current) return;
        if (isSessionEnded(failure)) void restore();
        else setError(sessionErrorText(failure, '文章加载失败'));
      } finally {
        if (number === requestNumber.current) {
          paging.current = false;
          setLoading(false);
          setRefreshing(false);
        }
      }
    },
    [generation, keyword, restore, status],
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

  function clearResults() {
    // 点击筛选时立即作废旧请求，包括下一页和旧请求的失败提示。
    requestNumber.current += 1;
    paging.current = false;
    setRows([]);
    setPage(0);
    setTotalPages(0);
    setError('');
    setLoading(true);
  }

  function submitSearch() {
    const text = search.trim();
    if (text === keyword) return;
    clearResults();
    setKeyword(text);
  }

  function clearSearch() {
    setSearch('');
    if (!keyword) return;
    clearResults();
    setKeyword('');
  }

  if (!account) return null;

  return (
    <AdminScreen
      title="文章"
      accessory={
        account.capabilities.permissionCodes.includes('blog:article:create') && (
          <ActionButton
            label="新建"
            onPress={() => router.push('/article-editor')}
            leading={
              <SymbolView
                name={{ ios: 'plus', android: 'add' }}
                size={16}
                tintColor={colors.textOnPrimary}
                accessible={false}
              />
            }
            style={styles.createButton}
          />
        )
      }
      refreshing={refreshing}
      onRefresh={() => void load(1, true)}>
      <View
        style={[
          styles.searchBar,
          {
            backgroundColor: colors.surface,
            borderColor: searchFocused ? colors.text : colors.hairline,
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
          placeholder="搜索标题或 Slug"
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

      <ScrollView
        horizontal
        showsHorizontalScrollIndicator={false}
        contentContainerStyle={styles.filterPills}>
        {filters.map((filter) => {
          const active = status === filter;
          const label = filter === null ? '全部' : statusLabels[filter];
          return (
            <PressableScale
              key={filter ?? 'all'}
              accessibilityRole="button"
              accessibilityLabel={label}
              accessibilityState={{ selected: active }}
              pressedScale={0.95}
              reboundScale={1.02}
              onPress={() => {
                if (status === filter) return;
                clearResults();
                setStatus(filter);
              }}
              style={[
                styles.pill,
                {
                  backgroundColor: active ? colors.text : colors.surface,
                  borderColor: active ? colors.text : colors.hairline,
                },
              ]}>
              <ThemedText
                style={[styles.pillText, { color: active ? colors.textOnPrimary : colors.textSecondary }]}>
                {label}
              </ThemedText>
            </PressableScale>
          );
        })}
      </ScrollView>

      {loading && rows.length === 0 && (
        <View style={styles.listStack} accessibilityLabel="正在加载文章">
          {[0, 1, 2].map((index) => (
            <View
              key={index}
              style={[
                styles.card,
                { backgroundColor: colors.surface, borderColor: colors.hairline },
                cardShadow(isDark),
              ]}>
              <View style={styles.tagRow}>
                <SkeletonBox width={56} height={22} radius={7} />
                <SkeletonBox width={40} height={22} radius={7} />
              </View>
              <SkeletonBox width="86%" height={18} radius={6} />
              <SkeletonBox width="48%" height={12} radius={5} />
            </View>
          ))}
        </View>
      )}

      <View style={styles.listStack}>
        {rows.map((row) => (
          <PressableScale
            key={row.articleId}
            accessibilityRole="button"
            accessibilityLabel={row.title}
            onPress={() => router.push({ pathname: '/article-editor', params: { id: row.articleId } })}
            style={[
              styles.card,
              { backgroundColor: colors.surface, borderColor: colors.hairline },
              cardShadow(isDark),
            ]}>
            <View style={styles.cardHeader}>
              <View style={styles.tagRow}>
                <AdminBadge label={statusLabels[row.status]} tone={statusTones[row.status]} dot />
                {row.visibility === 2 && <AdminBadge label="私密" tone="private" />}
                {row.articleType !== 1 && <AdminBadge label={row.articleType === 2 ? '转载' : '翻译'} />}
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
        ))}
      </View>

      {!loading && error ? (
        <View
          style={[
            styles.errorCard,
            { backgroundColor: colors.surface, borderColor: colors.hairline },
          ]}>
          <ThemedText type="small" themeColor="danger">
            {error}
          </ThemedText>
          <ActionButton label="重试" variant="secondary" onPress={() => void load(page + 1)} />
        </View>
      ) : null}

      {!loading && !error && rows.length === 0 && (
        <View
          style={[
            styles.emptyCard,
            { backgroundColor: colors.surface, borderColor: colors.hairline },
          ]}>
          <View style={[styles.emptyIcon, { backgroundColor: colors.backgroundElement }]}>
            <SymbolView
              name={{ ios: 'doc.text', android: 'article' }}
              size={22}
              tintColor={colors.textMuted}
              accessible={false}
            />
          </View>
          <ThemedText type="small" themeColor="textSecondary">
            没有匹配的文章
          </ThemedText>
        </View>
      )}

      {!loading && !error && page < totalPages && (
        <ActionButton label="加载更多" variant="secondary" onPress={() => void load(page + 1)} />
      )}
    </AdminScreen>
  );
}

const styles = StyleSheet.create({
  createButton: {
    minHeight: 48,
    paddingHorizontal: 14,
  },
  searchBar: {
    minHeight: 50,
    borderRadius: 14,
    borderWidth: 1,
    flexDirection: 'row',
    alignItems: 'center',
    paddingHorizontal: 2,
  },
  searchIcon: {
    width: 48,
    height: 48,
    alignItems: 'center',
    justifyContent: 'center',
  },
  searchInput: {
    flex: 1,
    minHeight: 48,
    fontSize: 14.5,
    paddingVertical: 0,
  },
  clearIcon: {
    width: 48,
    height: 48,
    alignItems: 'center',
    justifyContent: 'center',
  },
  filterPills: {
    flexDirection: 'row',
    gap: 8,
    paddingVertical: 2,
  },
  pill: {
    minHeight: 48,
    paddingHorizontal: 16,
    borderRadius: Radii.pill,
    borderWidth: 1,
    alignItems: 'center',
    justifyContent: 'center',
  },
  pillText: {
    fontSize: 13,
    fontWeight: '600',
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
  errorCard: {
    borderRadius: Radii.card,
    borderWidth: 1,
    padding: 15,
    gap: 12,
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
});
