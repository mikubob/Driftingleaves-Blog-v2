import { router, useLocalSearchParams, type Href } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useEffect } from 'react';
import { StyleSheet, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { AdminBadge } from '@/components/admin-badge';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ThemedText } from '@/components/themed-text';
import {
  CATEGORIES_HREF,
  CONFIGS_HREF,
  DASHBOARD_HREF,
  EXPERIENCES_HREF,
  FILES_HREF,
  LINKS_HREF,
  MUSIC_HREF,
  OWNER_PROFILE_HREF,
  PAGE_VIEWS_HREF,
  SKILLS_HREF,
  SOCIALS_HREF,
  STATISTICS_HREF,
  SUBSCRIPTIONS_HREF,
  TAGS_HREF,
  VISITORS_HREF,
} from '@/constants/routes';
import { Radii } from '@/constants/theme';
import SystemScreen from '@/features/system/system-screen';
import type { SystemResource } from '@/api/system';
import { useTheme } from '@/hooks/use-theme';
import type { PageComponentKey } from '@/session/navigation';
import { resolveAccountPage, useSession } from '@/session/session';

const destinations: Record<PageComponentKey, { href: Href } | { resource: SystemResource }> = {
  'content/article/index': { href: '/articles' },
  'content/comment/index': { href: { pathname: '/review', params: { queue: 'comments' } } },
  'content/message/index': { href: { pathname: '/review', params: { queue: 'messages' } } },
  'content/category/index': { href: CATEGORIES_HREF },
  'content/tag/index': { href: TAGS_HREF },
  'content/link/index': { href: LINKS_HREF },
  'content/file/index': { href: FILES_HREF },
  'content/music/index': { href: MUSIC_HREF },
  'content/rss/index': { href: SUBSCRIPTIONS_HREF },
  'system/config/index': { href: CONFIGS_HREF },
  'home/profile/index': { href: OWNER_PROFILE_HREF },
  'home/social/index': { href: SOCIALS_HREF },
  'cv/experience/index': { href: EXPERIENCES_HREF },
  'cv/skill/index': { href: SKILLS_HREF },
  'statistics/overview/index': { href: STATISTICS_HREF },
  'statistics/visitor/index': { href: VISITORS_HREF },
  'statistics/view/index': { href: PAGE_VIEWS_HREF },
  'system/user/index': { resource: 'users' },
  'system/role/index': { resource: 'roles' },
  'system/permission/index': { resource: 'permissions' },
  'system/menu/index': { resource: 'menus' },
  'system/log/index': { resource: 'operation-logs' },
};

/** 按当前账号授权打开管理页，拒绝未知组件、按钮节点和未授权深链。 */
export default function ManagePageScreen() {
  const colors = useTheme();
  const { state } = useSession();
  const params = useLocalSearchParams<{ component?: string; path?: string }>();
  const component = typeof params.component === 'string' ? params.component : undefined;
  const path = typeof params.path === 'string' ? params.path : undefined;
  const account = state.phase === 'ready' ? state.account : null;
  const resolved = account ? resolveAccountPage(account, { component, path }) : null;

  const destination = resolved ? destinations[resolved.component] : null;
  const href = destination && 'href' in destination ? destination.href : null;

  useEffect(() => {
    if (href) router.replace(href);
  }, [href]);

  if (!account || href) return null;
  if (resolved && destination && 'resource' in destination) {
    return (
      <SystemScreen key={account.generation + destination.resource}
        title={resolved.title} resource={destination.resource} account={account} />
    );
  }

  return (
    <SafeAreaView style={[styles.page, { backgroundColor: colors.background }]}>
      <View style={[styles.header, { borderBottomColor: colors.hairline }]}>
        <PressableScale
          accessibilityRole="button"
          accessibilityLabel="返回"
          onPress={() => (router.canGoBack() ? router.back() : router.replace(DASHBOARD_HREF))}
          style={styles.backButton}>
          <SymbolView
            name={{ ios: 'chevron.left', android: 'arrow_back' }}
            size={20}
            tintColor={colors.text}
            accessible={false}
          />
        </PressableScale>
        <ThemedText accessibilityRole="header" type="heading" numberOfLines={1} style={styles.headerTitle}>
          无法访问页面
        </ThemedText>
        <View style={styles.backButton} />
      </View>

      <View style={styles.body}>
        <View style={[styles.card, { backgroundColor: colors.surface, borderColor: colors.hairline }]}>
          <View style={[styles.iconWrap, { backgroundColor: colors.backgroundElement }]}>
            <SymbolView
              name={{ ios: 'hand.raised', android: 'block' }}
              size={24}
              tintColor={colors.danger}
              accessible={false}
            />
          </View>
          <AdminBadge label="访问受限" tone="danger" pill />
          <ThemedText type="heading" style={styles.cardTitle}>无法打开目标页面</ThemedText>
          <ThemedText type="small" themeColor="textSecondary" style={styles.cardDesc}>
            当前账号无法访问目标页面。
          </ThemedText>
          <ActionButton
            label="返回工作台"
            variant="secondary"
            onPress={() => router.replace(DASHBOARD_HREF)}
            style={styles.action}
          />
        </View>
      </View>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  page: {
    flex: 1,
  },
  header: {
    minHeight: 52,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 8,
    borderBottomWidth: StyleSheet.hairlineWidth,
  },
  backButton: {
    width: 48,
    height: 48,
    alignItems: 'center',
    justifyContent: 'center',
  },
  headerTitle: {
    flex: 1,
    textAlign: 'center',
    fontSize: 17,
    fontWeight: '600',
  },
  body: {
    flex: 1,
    padding: 16,
    justifyContent: 'center',
  },
  card: {
    borderRadius: Radii.card,
    borderWidth: 1,
    padding: 24,
    alignItems: 'center',
    gap: 12,
  },
  iconWrap: {
    width: 52,
    height: 52,
    borderRadius: 26,
    alignItems: 'center',
    justifyContent: 'center',
  },
  cardTitle: {
    fontSize: 18,
    fontWeight: '600',
    textAlign: 'center',
  },
  cardDesc: {
    textAlign: 'center',
    lineHeight: 20,
  },
  action: {
    marginTop: 6,
    minWidth: 148,
  },
});
