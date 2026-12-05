import { BlurTargetView, BlurView } from 'expo-blur';
import { Tabs, TabList, TabSlot, TabTrigger, type TabTriggerSlotProps } from 'expo-router/ui';
import { SymbolView, type SymbolViewProps } from 'expo-symbols';
import { useRef, useState, type ComponentRef } from 'react';
import { StyleSheet, useColorScheme, View } from 'react-native';
import { SafeAreaView, useSafeAreaInsets } from 'react-native-safe-area-context';

import { TabBarHeight } from '@/components/admin-screen';
import { PressableScale } from '@/components/pressable-scale';
import { ThemedText } from '@/components/themed-text';
import { DASHBOARD_HREF } from '@/constants/routes';
import { useTheme } from '@/hooks/use-theme';
import { canBrowseArticles, canBrowseReview, useSession } from '@/session/session';

const tabs = [
  { name: 'index', href: DASHBOARD_HREF, label: '工作台', icon: { ios: 'house', android: 'home' } },
  { name: 'review', href: '/review', label: '审核', icon: { ios: 'checkmark.circle', android: 'check_circle' } },
  { name: 'articles', href: '/articles', label: '文章', icon: { ios: 'doc.text', android: 'article' } },
  { name: 'me', href: '/me', label: '我的', icon: { ios: 'person', android: 'person' } },
] as const;

function parseCount(raw?: string) {
  if (!raw || !/^\d+$/.test(raw)) return 0;
  return Number.parseInt(raw, 10);
}

/** 底部毛玻璃四页签栏：仅展示当前账号有权访问的入口，并在审核图标右上角展示待审总数。 */
export default function TabLayout() {
  const colors = useTheme();
  const scheme = useColorScheme();
  const { bottom } = useSafeAreaInsets();
  const blurTarget = useRef<ComponentRef<typeof BlurTargetView>>(null);
  const [barHeight, setBarHeight] = useState(0);
  const { state, summary } = useSession();
  if (state.phase !== 'ready') return null;

  const { account } = state;
  const canComments = canBrowseReview(account, 'comments');
  const canMessages = canBrowseReview(account, 'messages');
  const pendingTotal =
    (canComments ? parseCount(summary?.pendingCommentCount) : 0) +
    (canMessages ? parseCount(summary?.pendingMessageCount) : 0);

  const visibleTabs = tabs.filter(({ name }) => {
    if (name === 'review') return canComments || canMessages;
    if (name === 'articles') return canBrowseArticles(account);
    return true;
  });

  return (
    <Tabs key={account.generation} options={{ backBehavior: 'firstRoute' }} style={styles.container}>
      <BlurTargetView ref={blurTarget} style={styles.container}>
        <TabBarHeight.Provider value={barHeight}>
          <TabSlot />
        </TabBarHeight.Provider>
      </BlurTargetView>
      <TabList asChild>
        <SafeAreaView
          edges={['left', 'right', 'bottom']}
          onLayout={(event) => setBarHeight(event.nativeEvent.layout.height)}
          style={[
            styles.bar,
            {
              borderTopColor: colors.hairline,
              paddingBottom: bottom > 0 ? 6 : 4,
            },
          ]}>
          <BlurView
            blurTarget={blurTarget}
            blurMethod="dimezisBlurViewSdk31Plus"
            tint={scheme === 'dark' ? 'dark' : 'light'}
            intensity={28}
            pointerEvents="none"
            style={StyleSheet.absoluteFill}>
            <View style={[StyleSheet.absoluteFill, { backgroundColor: colors.tabBar }]} />
          </BlurView>
          {visibleTabs.map(({ name, href, label, icon }) => (
            <TabTrigger key={name} name={name} href={href} asChild>
              <TabButton
                label={label}
                icon={icon}
                badgeCount={name === 'review' ? pendingTotal : 0}
              />
            </TabTrigger>
          ))}
        </SafeAreaView>
      </TabList>
    </Tabs>
  );
}

function TabButton({
  isFocused,
  onPress,
  onLongPress,
  label,
  icon,
  badgeCount = 0,
}: Partial<TabTriggerSlotProps> & {
  label: string;
  icon: SymbolViewProps['name'];
  badgeCount?: number;
}) {
  const colors = useTheme();
  const color = isFocused ? 'text' : 'textMuted';
  const badgeText = badgeCount > 99 ? '99+' : String(badgeCount);

  return (
    <PressableScale
      accessibilityLabel={label}
      accessibilityRole="tab"
      accessibilityState={{ selected: isFocused }}
      pressedScale={0.93}
      reboundScale={1.02}
      onPress={onPress}
      onLongPress={onLongPress}
      style={styles.button}>
      <View style={styles.buttonContent}>
        <View style={styles.iconWrap}>
          <SymbolView name={icon} size={22} tintColor={colors[color]} accessible={false} />
          {badgeCount > 0 && (
            <View style={[styles.badge, { backgroundColor: colors.badgeRed }]} accessible={false}>
              <ThemedText style={styles.badgeText}>{badgeText}</ThemedText>
            </View>
          )}
        </View>
        <ThemedText themeColor={color} style={[styles.label, isFocused && styles.selectedLabel]} numberOfLines={1}>
          {label}
        </ThemedText>
      </View>
    </PressableScale>
  );
}

const styles = StyleSheet.create({
  container: { flex: 1 },
  bar: {
    position: 'absolute',
    left: 0,
    right: 0,
    bottom: 0,
    flexDirection: 'row',
    paddingTop: 6,
    borderTopWidth: StyleSheet.hairlineWidth,
  },
  button: { flex: 1, justifyContent: 'center' },
  buttonContent: {
    minHeight: 48,
    paddingVertical: 3,
    gap: 3,
    alignItems: 'center',
    justifyContent: 'center',
  },
  iconWrap: {
    width: 28,
    height: 24,
    alignItems: 'center',
    justifyContent: 'center',
    position: 'relative',
  },
  badge: {
    position: 'absolute',
    top: -4,
    right: -12,
    minWidth: 16,
    minHeight: 16,
    paddingHorizontal: 4,
    paddingVertical: 1,
    borderRadius: 99,
    alignItems: 'center',
    justifyContent: 'center',
  },
  badgeText: {
    color: '#ffffff',
    fontSize: 10,
    lineHeight: 13,
    fontWeight: '700',
    fontVariant: ['tabular-nums'],
  },
  label: {
    fontSize: 11,
    lineHeight: 15,
    textAlign: 'center',
    fontWeight: '500',
  },
  selectedLabel: {
    fontWeight: '600',
  },
});
