import { BlurTargetView, BlurView } from 'expo-blur';
import { Tabs, TabList, TabSlot, TabTrigger, type TabTriggerSlotProps } from 'expo-router/ui';
import { SymbolView, type SymbolViewProps } from 'expo-symbols';
import { useRef, useState, type ComponentRef } from 'react';
import { StyleSheet, View } from 'react-native';
import { SafeAreaView, useSafeAreaInsets } from 'react-native-safe-area-context';

import { TabBarHeight } from '@/components/admin-screen';
import { PressableScale } from '@/components/pressable-scale';
import { ThemedText } from '@/components/themed-text';
import { DASHBOARD_HREF } from '@/constants/routes';
import { useTheme } from '@/hooks/use-theme';
import { hapticSelection } from '@/lib/haptics';
import {
  canBrowseReview,
  isArticlesMenuVisible,
  isReviewMenuVisible,
  useSession,
} from '@/session/session';

const tabs = [
  {
    name: 'index',
    href: DASHBOARD_HREF,
    label: '工作台',
    icon: { ios: 'house', android: 'home' },
    activeIcon: { ios: 'house.fill', android: 'home' },
  },
  {
    name: 'review',
    href: '/review',
    label: '审核',
    icon: { ios: 'checkmark.circle', android: 'check_circle' },
    activeIcon: { ios: 'checkmark.circle.fill', android: 'check_circle' },
  },
  {
    name: 'articles',
    href: '/articles',
    label: '文章',
    icon: { ios: 'doc.text', android: 'article' },
    activeIcon: { ios: 'doc.text.fill', android: 'article' },
  },
  {
    name: 'me',
    href: '/me',
    label: '我的',
    icon: { ios: 'person', android: 'person' },
    activeIcon: { ios: 'person.fill', android: 'person' },
  },
] as const;

/** 将待审数字字符串解析为非负整数，格式无效时返回 0。 */
function parseCount(raw?: string) {
  if (!raw || !/^\d+$/.test(raw)) return 0;
  return Number.parseInt(raw, 10);
}

/** 底部毛玻璃四页签栏：仅展示当前账号有权访问的入口，并在审核图标右上角展示待审总数。 */
export default function TabLayout() {
  const colors = useTheme();
  const { bottom } = useSafeAreaInsets();
  const blurTarget = useRef<ComponentRef<typeof BlurTargetView>>(null);
  const [barHeight, setBarHeight] = useState(0);
  const { state, summary } = useSession();
  if (state.phase !== 'ready') return null;

  const { account } = state;
  const canComments = canBrowseReview(account, 'comments');
  const canMessages = canBrowseReview(account, 'messages');
  const showReviewTab = isReviewMenuVisible(account, 'comments') || isReviewMenuVisible(account, 'messages');
  const showArticlesTab = isArticlesMenuVisible(account);
  const pendingTotal =
    (canComments ? parseCount(summary?.pendingCommentCount) : 0) +
    (canMessages ? parseCount(summary?.pendingMessageCount) : 0);

  const visibleTabs = tabs.filter(({ name }) => {
    if (name === 'review') return showReviewTab;
    if (name === 'articles') return showArticlesTab;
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
          style={StyleSheet.flatten([
            styles.bar,
            {
              borderTopColor: colors.hairline,
              paddingBottom: bottom > 0 ? 8 : 4,
            },
          ])}>
          <BlurView
            blurTarget={blurTarget}
            blurMethod="dimezisBlurViewSdk31Plus"
            tint={colors.isDark ? 'dark' : 'light'}
            intensity={28}
            pointerEvents="none"
            style={StyleSheet.absoluteFill}>
            <View style={[StyleSheet.absoluteFill, { backgroundColor: colors.tabBar }]} />
          </BlurView>
          {visibleTabs.map(({ name, href, label, icon, activeIcon }) => (
            <TabTrigger key={name} name={name} href={href} asChild>
              <TabButton
                label={label}
                icon={icon}
                activeIcon={activeIcon}
                badgeCount={name === 'review' ? pendingTotal : 0}
              />
            </TabTrigger>
          ))}
        </SafeAreaView>
      </TabList>
    </Tabs>
  );
}

/** 底部页签栏单项按钮，展示图标、标题与可选红点计数。 */
function TabButton({
  isFocused,
  onPress,
  onLongPress,
  label,
  icon,
  activeIcon,
  badgeCount = 0,
}: Partial<TabTriggerSlotProps> & {
  label: string;
  icon: SymbolViewProps['name'];
  activeIcon: SymbolViewProps['name'];
  badgeCount?: number;
}) {
  const colors = useTheme();
  const color = isFocused ? 'text' : 'textMuted';
  const badgeText = badgeCount > 99 ? '99+' : String(badgeCount);

  return (
    <PressableScale
      accessibilityLabel={badgeCount > 0 ? `${label}，${badgeCount} 条待审` : label}
      accessibilityRole="tab"
      accessibilityState={{ selected: isFocused }}
      pressedScale={0.93}
      reboundScale={1.02}
      onPress={(event) => {
        if (!isFocused) hapticSelection();
        onPress?.(event);
      }}
      onLongPress={onLongPress}
      style={styles.button}>
      <View style={styles.buttonContent}>
        <View style={styles.iconWrap}>
          {isFocused && (
            <View
              pointerEvents="none"
              style={[StyleSheet.absoluteFill, styles.indicator, { backgroundColor: colors.tabIndicator }]}
            />
          )}
          <SymbolView name={isFocused ? activeIcon : icon} size={22}
            tintColor={colors[color]} accessible={false} />
          {badgeCount > 0 && (
            <View style={[styles.badge, { backgroundColor: colors.badgeRed }]} accessible={false}>
              <ThemedText
                maxFontSizeMultiplier={1.2}
                numberOfLines={1}
                style={[styles.badgeText, { color: colors.textOnPrimary }]}>
                {badgeText}
              </ThemedText>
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
    paddingTop: 8,
    borderTopWidth: StyleSheet.hairlineWidth,
  },
  button: { flex: 1, justifyContent: 'center' },
  buttonContent: {
    minHeight: 48,
    paddingVertical: 4,
    gap: 4,
    alignItems: 'center',
    justifyContent: 'center',
  },
  iconWrap: {
    width: 60,
    height: 32,
    alignItems: 'center',
    justifyContent: 'center',
    position: 'relative',
  },
  indicator: {
    borderRadius: 16,
    overflow: 'hidden',
  },
  badge: {
    position: 'absolute',
    top: -4,
    left: '58%',
    maxWidth: 40,
    minWidth: 16,
    minHeight: 16,
    paddingHorizontal: 4,
    paddingVertical: 1,
    borderRadius: 99,
    alignItems: 'center',
    justifyContent: 'center',
  },
  badgeText: {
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
