import { useScrollToTop } from 'expo-router';
import { createContext, use, useRef, useState, type ComponentRef, type ReactNode } from 'react';
import { Pressable, RefreshControl, ScrollView, StyleSheet } from 'react-native';
import Animated, {
  Extrapolation,
  interpolate,
  runOnJS,
  useAnimatedReaction,
  useAnimatedScrollHandler,
  useAnimatedStyle,
  useDerivedValue,
  useReducedMotion,
  useSharedValue,
} from 'react-native-reanimated';
import { SafeAreaView, useSafeAreaInsets } from 'react-native-safe-area-context';

import { AdminHeaderActions, AdminNavigationBar, type AdminHeaderActionsProps } from '@/components/admin-navigation-bar';
import { ThemedText } from '@/components/themed-text';
import { MaxContentWidth } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { getAdminHeaderScroll, SMALL_TITLE_ENTER_OFFSET } from '@/lib/admin-header';

/** 提供底部页签栏实际高度，供滚动内容区底部留白避开遮挡。 */
export const TabBarHeight = createContext(0);

type AdminScreenProps = AdminHeaderActionsProps & {
  title: string;
  titleNode?: ReactNode;
  titleMeta?: ReactNode;
  leading?: ReactNode;
  refreshing?: boolean;
  onRefresh?: () => void;
  children: ReactNode;
};

/** 固定管理页导航栏，随滚动在大小标题之间交接。 */
export function AdminScreen({
  title,
  titleNode,
  titleMeta,
  leading,
  primary,
  secondary,
  onFinishSelection,
  selectionBusy,
  refreshing = false,
  onRefresh,
  children,
}: AdminScreenProps) {
  const colors = useTheme();
  const { bottom } = useSafeAreaInsets();
  const barHeight = use(TabBarHeight);
  const scrollView = useRef<ComponentRef<typeof ScrollView>>(null);
  const offset = useSharedValue(0);
  const titleEnd = useSharedValue(0);
  const contentHeight = useSharedValue(0);
  const viewportHeight = useSharedValue(0);
  const reduceMotion = useReducedMotion();
  const [collapsed, setCollapsed] = useState(false);
  useScrollToTop(scrollView);

  const onScroll = useAnimatedScrollHandler(({ contentOffset }) => {
    offset.value = contentOffset.y;
  });
  const headerScroll = useDerivedValue(() =>
    getAdminHeaderScroll(offset.value, titleEnd.value, contentHeight.value, viewportHeight.value),
  );

  // 只有标题交接时才通知 React，滚动插值留在 UI 线程。
  useAnimatedReaction(
    () => headerScroll.value.collapsed,
    (next, previous) => {
      if (next !== previous && (previous !== null || next)) {
        runOnJS(setCollapsed)(next);
      }
    },
  );

  const largeTitleStyle = useAnimatedStyle(() => {
    const { scroll, titleEnd, canCollapse, collapsed, largeFadeStart } = headerScroll.value;
    if (!canCollapse) return { opacity: 1 };
    if (reduceMotion) return { opacity: collapsed ? 0 : 1 };
    return {
      opacity: interpolate(scroll, [largeFadeStart, titleEnd], [1, 0], Extrapolation.CLAMP),
    };
  });
  const smallTitleOpacity = useDerivedValue(() => {
    const { scroll, titleEnd, collapsed, smallFadeEnd } = headerScroll.value;
    if (!collapsed) return 0;
    if (reduceMotion || smallFadeEnd <= titleEnd) return 1;
    return interpolate(scroll, [titleEnd, smallFadeEnd], [0, 1], Extrapolation.CLAMP);
  });
  const smallTitleStyle = useAnimatedStyle(() => ({
    opacity: smallTitleOpacity.value,
    transform: [{ translateY: reduceMotion ? 0 : (1 - smallTitleOpacity.value) * SMALL_TITLE_ENTER_OFFSET }],
  }));
  const separatorStyle = useAnimatedStyle(() => ({ opacity: smallTitleOpacity.value }));

  return (
    <SafeAreaView edges={['top', 'left', 'right']} style={[styles.page, { backgroundColor: colors.background }]}>
      <AdminNavigationBar
        leading={leading}
        trailing={
          <AdminHeaderActions
            primary={primary}
            secondary={secondary}
            onFinishSelection={onFinishSelection}
            selectionBusy={selectionBusy}
          />
        }
        separatorStyle={separatorStyle}>
        <Animated.View
          style={[styles.smallTitle, smallTitleStyle]}
          pointerEvents={collapsed ? 'auto' : 'none'}
          accessibilityElementsHidden={!collapsed}
          importantForAccessibility={collapsed ? 'auto' : 'no-hide-descendants'}>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel={`${title}，回到顶部`}
            onPress={() => scrollView.current?.scrollTo({ y: 0, animated: !reduceMotion })}
            style={styles.titleButton}>
            <ThemedText type="heading" numberOfLines={1} maxFontSizeMultiplier={2} style={styles.centeredText}>
              {title}
            </ThemedText>
          </Pressable>
        </Animated.View>
      </AdminNavigationBar>

      <Animated.ScrollView
        ref={scrollView}
        onScroll={onScroll}
        onLayout={({ nativeEvent }) => viewportHeight.set(nativeEvent.layout.height)}
        onContentSizeChange={(_, height) => contentHeight.set(height)}
        scrollEventThrottle={16}
        keyboardShouldPersistTaps="handled"
        refreshControl={
          onRefresh ? (
            <RefreshControl
              refreshing={refreshing}
              onRefresh={onRefresh}
              tintColor={colors.text}
              colors={[colors.text]}
              progressBackgroundColor={colors.surface}
            />
          ) : undefined
        }
        contentContainerStyle={[
          styles.content,
          { paddingBottom: 20 + Math.max(bottom, barHeight) },
        ]}>
        <Animated.View
          style={[styles.largeTitle, largeTitleStyle]}
          onLayout={({ nativeEvent: { layout } }) => titleEnd.set(layout.y + layout.height)}
          pointerEvents={collapsed ? 'none' : 'auto'}
          accessibilityElementsHidden={collapsed}
          importantForAccessibility={collapsed ? 'no-hide-descendants' : 'auto'}>
          {titleNode ?? <ThemedText accessibilityRole="header" type="title">{title}</ThemedText>}
          {titleMeta}
        </Animated.View>
        {children}
      </Animated.ScrollView>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  page: {
    flex: 1,
  },
  smallTitle: {
    flex: 1,
    opacity: 0,
  },
  titleButton: {
    flex: 1,
    justifyContent: 'center',
  },
  centeredText: {
    textAlign: 'center',
  },
  content: {
    width: '100%',
    maxWidth: MaxContentWidth,
    alignSelf: 'center',
    paddingHorizontal: 16,
    paddingTop: 12,
    gap: 12,
  },
  largeTitle: {
    alignItems: 'flex-start',
    gap: 4,
    paddingBottom: 4,
  },
});
