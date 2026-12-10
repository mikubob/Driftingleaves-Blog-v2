import { BlurTargetView, BlurView } from 'expo-blur';
import { useScrollToTop } from 'expo-router';
import { createContext, use, useRef, useState, type ComponentRef, type ReactNode } from 'react';
import { Pressable, RefreshControl, StyleSheet, useWindowDimensions, View } from 'react-native';
import Animated, {
  Extrapolation,
  interpolate,
  useAnimatedReaction,
  useAnimatedScrollHandler,
  useAnimatedStyle,
  useSharedValue,
} from 'react-native-reanimated';
import { SafeAreaView, useSafeAreaInsets } from 'react-native-safe-area-context';
import { scheduleOnRN } from 'react-native-worklets';

import { ThemedText } from '@/components/themed-text';
import { MaxContentWidth } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';

/** 提供底部页签栏实际高度，供滚动内容区底部留白避开遮挡。 */
export const TabBarHeight = createContext(0);

type AdminScreenProps = {
  title: string;
  /** 可选自定义大标题节点（例如工作台“你好，昵称.”灰色句点）。 */
  titleNode?: ReactNode;
  leading?: ReactNode;
  accessory?: ReactNode;
  floatingAccessory?: ReactNode;
  refreshing?: boolean;
  onRefresh?: () => void;
  children: ReactNode;
};

/** 一级页主壳：首屏展示 28sp 苹果大标题，向下滚动后悬浮毛玻璃顶栏平滑浮现。 */
export function AdminScreen({
  title,
  titleNode,
  leading,
  accessory,
  floatingAccessory = accessory,
  refreshing = false,
  onRefresh,
  children,
}: AdminScreenProps) {
  const colors = useTheme();
  const { top, bottom } = useSafeAreaInsets();
  const { width } = useWindowDimensions();
  const barHeight = use(TabBarHeight);
  const blurTarget = useRef<ComponentRef<typeof BlurTargetView>>(null);
  const scrollView = useRef<ComponentRef<typeof Animated.ScrollView>>(null);
  const scrollY = useSharedValue(0);
  const [floatingActive, setFloatingActive] = useState(false);
  const [accessoryWidth, setAccessoryWidth] = useState(0);
  const titleInset = Math.min(accessoryWidth, Math.max(0, Math.min(width, MaxContentWidth) - accessoryWidth - 168));
  useScrollToTop(scrollView);

  const onScroll = useAnimatedScrollHandler({
    onScroll: (event) => {
      scrollY.value = event.contentOffset.y;
    },
  });

  useAnimatedReaction(
    () => scrollY.value >= 24,
    (active, previous) => {
      if (active !== previous) scheduleOnRN(setFloatingActive, active);
    },
  );

  const barOpacityStyle = useAnimatedStyle(() => ({
    opacity: interpolate(scrollY.value, [18, 42], [0, 1], Extrapolation.CLAMP),
  }));

  const titleMotionStyle = useAnimatedStyle(() => ({
    transform: [{ translateY: interpolate(scrollY.value, [18, 42], [5, 0], Extrapolation.CLAMP) }],
  }));

  return (
    <SafeAreaView edges={['left', 'right']} style={[styles.page, { backgroundColor: colors.background }]}>
      <BlurTargetView ref={blurTarget} style={styles.page}>
        <Animated.ScrollView
          ref={scrollView}
          onScroll={onScroll}
          scrollEventThrottle={16}
          keyboardShouldPersistTaps="handled"
          refreshControl={
            onRefresh ? (
              <RefreshControl
                refreshing={refreshing}
                onRefresh={onRefresh}
                progressViewOffset={top}
                tintColor={colors.text}
                colors={[colors.text]}
                progressBackgroundColor={colors.surface}
              />
            ) : undefined
          }
          contentContainerStyle={[
            styles.content,
            { paddingTop: top + 12, paddingBottom: 20 + Math.max(bottom, barHeight) },
          ]}>
          <View style={styles.heading}>
            <View style={styles.headingLeft}>
              {leading}
              {titleNode ?? (
                <ThemedText accessibilityRole="header" type="title" style={styles.title}>
                  {title}
                </ThemedText>
              )}
            </View>
            {!!accessory && (
              <View
                pointerEvents={floatingActive ? 'none' : 'auto'}
                importantForAccessibility={floatingActive ? 'no-hide-descendants' : 'auto'}
                accessibilityElementsHidden={floatingActive}>
                {accessory}
              </View>
            )}
          </View>
          {children}
        </Animated.ScrollView>
      </BlurTargetView>

      <Animated.View
        pointerEvents={floatingActive ? 'auto' : 'none'}
        importantForAccessibility={floatingActive ? 'auto' : 'no-hide-descendants'}
        accessibilityElementsHidden={!floatingActive}
        style={[
          styles.floatingBar,
          { paddingTop: top, borderBottomColor: colors.hairline },
          barOpacityStyle,
        ]}>
        <BlurView
          blurTarget={blurTarget}
          blurMethod="dimezisBlurViewSdk31Plus"
          tint={colors.isDark ? 'dark' : 'light'}
          intensity={26}
          pointerEvents="none"
          style={StyleSheet.absoluteFill}>
          <View style={[StyleSheet.absoluteFill, { backgroundColor: colors.glass }]} />
        </BlurView>
        <View style={styles.floatingContent}>
          {!!floatingAccessory && titleInset > 0 && <View style={{ width: titleInset }} />}
          <Pressable
            accessibilityRole="button"
            accessibilityLabel={`${title}，回到顶部`}
            onPress={() => scrollView.current?.scrollTo({ y: 0, animated: true })}
            style={styles.floatingTitleWrap}>
            <Animated.View style={titleMotionStyle}>
              <ThemedText type="heading" numberOfLines={1} style={styles.floatingTitle}>
                {title}
              </ThemedText>
            </Animated.View>
          </Pressable>
          {!!floatingAccessory && (
            <View
              style={styles.floatingActions}
              onLayout={(event) => setAccessoryWidth(event.nativeEvent.layout.width)}>
              {floatingAccessory}
            </View>
          )}
        </View>
      </Animated.View>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  page: {
    flex: 1,
  },
  floatingBar: {
    position: 'absolute',
    top: 0,
    left: 0,
    right: 0,
    zIndex: 20,
    borderBottomWidth: StyleSheet.hairlineWidth,
  },
  floatingContent: {
    width: '100%',
    maxWidth: MaxContentWidth,
    alignSelf: 'center',
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
    paddingHorizontal: 16,
  },
  floatingTitleWrap: {
    flex: 1,
    minHeight: 48,
    justifyContent: 'center',
  },
  floatingActions: {
    maxWidth: '64%',
  },
  floatingTitle: {
    fontSize: 16,
    fontWeight: '600',
    letterSpacing: -0.2,
    textAlign: 'center',
  },
  content: {
    width: '100%',
    maxWidth: MaxContentWidth,
    alignSelf: 'center',
    paddingHorizontal: 16,
    gap: 12,
  },
  heading: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 10,
    paddingHorizontal: 2,
    paddingBottom: 2,
  },
  headingLeft: {
    flex: 1,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 4,
    minWidth: 160,
  },
  title: {
    flexGrow: 1,
    flexShrink: 1,
  },
});
