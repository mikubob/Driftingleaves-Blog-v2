import { BlurTargetView, BlurView } from 'expo-blur';
import { useScrollToTop } from 'expo-router';
import { createContext, use, useRef, type ComponentRef, type ReactNode } from 'react';
import { RefreshControl, StyleSheet, useColorScheme, View } from 'react-native';
import Animated, {
  Extrapolation,
  interpolate,
  useAnimatedScrollHandler,
  useAnimatedStyle,
  useSharedValue,
} from 'react-native-reanimated';
import { SafeAreaView, useSafeAreaInsets } from 'react-native-safe-area-context';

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
  refreshing = false,
  onRefresh,
  children,
}: AdminScreenProps) {
  const colors = useTheme();
  const scheme = useColorScheme();
  const { top, bottom } = useSafeAreaInsets();
  const barHeight = use(TabBarHeight);
  const blurTarget = useRef<ComponentRef<typeof BlurTargetView>>(null);
  const scrollView = useRef<ComponentRef<typeof Animated.ScrollView>>(null);
  const scrollY = useSharedValue(0);
  useScrollToTop(scrollView);

  const onScroll = useAnimatedScrollHandler({
    onScroll: (event) => {
      scrollY.value = event.contentOffset.y;
    },
  });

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
                tintColor={colors.info}
                colors={[colors.info]}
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
            {accessory}
          </View>
          {children}
        </Animated.ScrollView>
      </BlurTargetView>

      <Animated.View
        pointerEvents="none"
        importantForAccessibility="no-hide-descendants"
        accessibilityElementsHidden
        style={[
          styles.floatingBar,
          { paddingTop: top, borderBottomColor: colors.hairline },
          barOpacityStyle,
        ]}>
        <BlurView
          blurTarget={blurTarget}
          blurMethod="dimezisBlurViewSdk31Plus"
          tint={scheme === 'dark' ? 'dark' : 'light'}
          intensity={26}
          style={StyleSheet.absoluteFill}>
          <View style={[StyleSheet.absoluteFill, { backgroundColor: colors.glass }]} />
        </BlurView>
        <Animated.View style={[styles.floatingTitleWrap, titleMotionStyle]}>
          <ThemedText type="heading" numberOfLines={1} style={styles.floatingTitle}>
            {title}
          </ThemedText>
        </Animated.View>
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
  floatingTitleWrap: {
    height: 44,
    alignItems: 'center',
    justifyContent: 'center',
    paddingHorizontal: 24,
  },
  floatingTitle: {
    fontSize: 16,
    fontWeight: '600',
    letterSpacing: -0.2,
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
