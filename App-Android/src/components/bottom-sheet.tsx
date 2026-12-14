import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useState, type ReactNode } from 'react';
import {
  KeyboardAvoidingView,
  Modal,
  Platform,
  Pressable,
  useWindowDimensions,
  StyleSheet,
  View,
} from 'react-native';
import { GestureDetector, GestureHandlerRootView, useNativeGesture, usePanGesture } from 'react-native-gesture-handler';
import Animated, {
  cancelAnimation,
  Easing,
  useAnimatedScrollHandler,
  useAnimatedStyle,
  useSharedValue,
  withSpring,
  withTiming,
} from 'react-native-reanimated';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { scheduleOnRN } from 'react-native-worklets';

import { ThemedText } from '@/components/themed-text';
import { ToastPill, type ToastTone } from '@/components/toast-pill';
import { MaxContentWidth, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { sheetDestination } from '@/lib/sheet-destination';
import { hapticLight } from '@/lib/haptics';

type BottomSheetProps = {
  title: string;
  headerAction?: ReactNode;
  /** 抽屉已有取消按钮时，隐藏标题栏的关闭按钮。 */
  hideCloseButton?: boolean;
  close: () => void;
  /** 菜单项可先收起抽屉，再由 close 执行已选操作。 */
  children: ReactNode | ((dismiss: () => void) => ReactNode);
  footer?: ReactNode;
  dismissDisabled?: boolean;
  /** 紧凑确认抽屉按内容自适应高度，长内容抽屉默认支持半屏/全屏双停靠点。 */
  compact?: boolean;
  /** 抽屉打开期间需要浮于遮罩之上的轻提示消息。 */
  toast?: { message?: string; tone?: ToastTone };
};

/** 苹果风格底部抽屉：独立遮罩淡入 + 100% 不透明抽屉主体上滑，支持跟手拖拽、键盘避让与半屏/全屏停靠。 */
export function BottomSheet({ title, headerAction, hideCloseButton = false, close, children, footer, dismissDisabled = false, compact = false, toast }: BottomSheetProps) {
  const colors = useTheme();
  const insets = useSafeAreaInsets();
  const { height } = useWindowDimensions();
  const [availableHeight, setAvailableHeight] = useState(height);
  const [expanded, setExpanded] = useState(false);
  const [dismissing, setDismissing] = useState(false);
  const [footerHeight, setFooterHeight] = useState(0);
  const panelHeight = Math.round(availableHeight * 0.9);
  const collapsedHeight = Math.round(availableHeight * 0.66);
  const collapsedOffset = panelHeight - collapsedHeight;
  const detent = compact || expanded ? 0 : collapsedOffset;

  const closing = useSharedValue(false);
  const scrimOpacity = useSharedValue(0);
  const translateY = useSharedValue(height);
  const scrollY = useSharedValue(0);
  const headerHeight = useSharedValue(0);
  const startsOnHeader = useSharedValue(false);
  const dragOrigin = useSharedValue<number | null>(null);
  const dragStart = useSharedValue(0);

  useEffect(() => {
    scrimOpacity.set(withTiming(1, { duration: 200, easing: Easing.out(Easing.quad) }));
  }, [scrimOpacity]);

  useEffect(() => {
    if (!closing.get()) translateY.set(withSpring(detent, { damping: 24, stiffness: 260, mass: 0.85 }));
  }, [closing, detent, translateY]);

  const dismiss = useCallback(() => {
    if (dismissDisabled || closing.get()) return;
    closing.set(true);
    setDismissing(true);
    scrimOpacity.set(withTiming(0, { duration: 160, easing: Easing.in(Easing.quad) }));
    translateY.set(
      withTiming(availableHeight, { duration: 180, easing: Easing.in(Easing.cubic) }, (finished) => {
        'worklet';
        if (finished) scheduleOnRN(close);
      }),
    );
  }, [availableHeight, close, closing, dismissDisabled, scrimOpacity, translateY]);

  const scrimStyle = useAnimatedStyle(() => ({
    opacity: scrimOpacity.value,
  }));

  const panelStyle = useAnimatedStyle(() => ({
    transform: [{ translateY: translateY.value }],
  }));

  const footerStyle = useAnimatedStyle(() => ({
    // 抵消停靠点之间的位移，底部操作栏保持贴住安全区。
    transform: [{ translateY: -Math.min(translateY.value, collapsedOffset) }],
  }));

  const onScroll = useAnimatedScrollHandler(({ contentOffset }) => {
    scrollY.value = contentOffset.y;
  });

  function changeDetent(nextExpanded: boolean) {
    hapticLight();
    setExpanded(nextExpanded);
  }

  const nativeScroll = useNativeGesture({});
  const pan = usePanGesture({
    enabled: !dismissDisabled && !dismissing,
    activeOffsetY: [-8, 8],
    failOffsetX: [-16, 16],
    simultaneousWith: nativeScroll,
    onBegin: ({ y }) => {
      'worklet';
      startsOnHeader.value = y <= headerHeight.value;
      dragOrigin.value = null;
    },
    onUpdate: ({ translationY, changeY }) => {
      'worklet';
      if (closing.value) return;
      if (dragOrigin.value === null) {
        // 内容先正常滚动，到顶后向下继续拖动时才移动抽屉。
        if (!startsOnHeader.value && (scrollY.value > 0 || changeY <= 0)) return;
        cancelAnimation(translateY);
        dragStart.value = translateY.value;
        dragOrigin.value = translationY - changeY;
      }
      const position = dragStart.value + translationY - dragOrigin.value;
      translateY.set(Math.max(0, position));
    },
    onDeactivate: ({ translationY, velocityY, canceled }) => {
      'worklet';
      if (dragOrigin.value === null || closing.value) return;
      const dy = translationY - dragOrigin.value;
      dragOrigin.value = null;
      if (!canceled) {
        const destination = sheetDestination(compact, expanded, dy, velocityY, availableHeight);
        if (destination === 'dismiss') {
          scheduleOnRN(dismiss);
          return;
        }
        if (destination === 'expand' || destination === 'collapse') {
          scheduleOnRN(changeDetent, destination === 'expand');
          return;
        }
      }
      translateY.set(withSpring(detent, { damping: 24, stiffness: 260, mass: 0.85 }));
    },
  });

  const footerContent = footer && <View style={[styles.footer, { borderTopColor: colors.hairline }]}>{footer}</View>;
  const handle = (
    <View style={[styles.handle, {
      backgroundColor: colors.textMuted,
      opacity: colors.isDark ? 0.8 : 0.35,
    }]} />
  );

  return (
    <Modal transparent animationType="none" statusBarTranslucent navigationBarTranslucent onRequestClose={dismiss}>
      <GestureHandlerRootView style={styles.root}>
        <KeyboardAvoidingView behavior={Platform.OS === 'ios' ? 'padding' : undefined} style={styles.root}>
          <View
            style={styles.overlay}
            accessibilityViewIsModal
            onLayout={(event) => setAvailableHeight(event.nativeEvent.layout.height)}>
            <Animated.View style={[StyleSheet.absoluteFill, { backgroundColor: colors.scrim }, scrimStyle]}>
              <Pressable
                accessible={false}
                disabled={dismissDisabled || dismissing}
                style={StyleSheet.absoluteFill}
                onPress={dismiss}
              />
            </Animated.View>
            <GestureDetector gesture={pan}>
              <Animated.View
                pointerEvents={dismissing ? 'none' : 'auto'}
                style={[
                  styles.sheetFrame,
                  compact ? styles.compactSheet : { height: panelHeight },
                  { backgroundColor: colors.sheet, borderTopColor: colors.hairline },
                  panelStyle,
                ]}>
                <View style={[
                  compact ? styles.compactInner : { height: expanded ? panelHeight : collapsedHeight },
                  { paddingLeft: insets.left, paddingRight: insets.right },
                ]}>
                  <View
                    onLayout={(event) => headerHeight.set(event.nativeEvent.layout.height)}
                    style={[styles.dragRegion, { borderBottomColor: colors.hairline }]}>
                    {compact ? (
                      <View style={styles.handleRow}>{handle}</View>
                    ) : (
                      <Pressable
                        accessibilityRole="button"
                        accessibilityLabel={expanded ? '缩小抽屉' : '展开抽屉'}
                        accessibilityState={{ disabled: dismissDisabled || dismissing }}
                        hitSlop={{ top: 12, bottom: 16, left: 24, right: 24 }}
                        disabled={dismissDisabled || dismissing}
                        onPress={() => changeDetent(!expanded)}
                        style={styles.handleRow}>
                        {handle}
                      </Pressable>
                    )}
                    <View style={styles.headerRow}>
                      <ThemedText accessibilityRole="header" type="heading" style={styles.heading}>
                        {title}
                      </ThemedText>
                      {headerAction}
                      {!hideCloseButton && (
                        <Pressable
                          accessibilityRole="button"
                          accessibilityLabel="关闭"
                          accessibilityState={{ disabled: dismissDisabled || dismissing }}
                          disabled={dismissDisabled || dismissing}
                          onPress={dismiss}
                          style={styles.closeHit}>
                          <View style={[styles.closeCircle, { backgroundColor: colors.backgroundElement }]}>
                            <SymbolView
                              name={{ ios: 'xmark', android: 'close' }}
                              size={15}
                              tintColor={dismissDisabled ? colors.textMuted : colors.textSecondary}
                              accessible={false}
                            />
                          </View>
                        </Pressable>
                      )}
                    </View>
                  </View>
                  <GestureDetector gesture={nativeScroll}>
                    <Animated.ScrollView
                      style={[styles.scroll, !compact && styles.fullScroll]}
                      onScroll={onScroll}
                      scrollEventThrottle={16}
                      keyboardShouldPersistTaps="handled"
                      contentContainerStyle={styles.content}
                      bounces={false}
                      overScrollMode="never"
                      showsVerticalScrollIndicator={false}>
                      {typeof children === 'function' ? children(dismiss) : children}
                    </Animated.ScrollView>
                  </GestureDetector>
                  {compact && footerContent}
                  <View style={{ height: !compact && footer ? footerHeight : insets.bottom }} />
                </View>
                {!compact && footerContent && (
                  <Animated.View
                    onLayout={(event) => setFooterHeight(event.nativeEvent.layout.height)}
                    style={[styles.fixedFooter, {
                      backgroundColor: colors.sheet,
                      paddingBottom: insets.bottom,
                      paddingLeft: insets.left,
                      paddingRight: insets.right,
                    }, footerStyle]}>
                    {footerContent}
                  </Animated.View>
                )}
              </Animated.View>
            </GestureDetector>
          </View>
        </KeyboardAvoidingView>
        {toast ? <ToastPill message={toast.message} tone={toast.tone} /> : null}
      </GestureHandlerRootView>
    </Modal>
  );
}

const styles = StyleSheet.create({
  root: { flex: 1 },
  overlay: {
    flex: 1,
    justifyContent: 'flex-end',
  },
  sheetFrame: {
    width: '100%',
    maxWidth: MaxContentWidth,
    alignSelf: 'center',
    borderTopLeftRadius: Radii.sheet,
    borderTopRightRadius: Radii.sheet,
    borderTopWidth: StyleSheet.hairlineWidth,
    overflow: 'hidden',
    shadowColor: '#000000',
    shadowOpacity: 0.24,
    shadowRadius: 24,
    shadowOffset: { width: 0, height: -8 },
    elevation: 16,
  },
  compactSheet: {
    maxHeight: '84%',
  },
  compactInner: {
    flexShrink: 1,
  },
  dragRegion: {
    flexShrink: 0,
    borderBottomWidth: StyleSheet.hairlineWidth,
  },
  handleRow: {
    minHeight: 32,
    paddingTop: 12,
    paddingBottom: 8,
    alignItems: 'center',
    justifyContent: 'center',
  },
  handle: {
    width: 38,
    height: 4.5,
    borderRadius: 99,
  },
  headerRow: {
    minHeight: 48,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 16,
    gap: 8,
  },
  heading: {
    flex: 1,
    fontSize: 16,
    lineHeight: 22,
    fontWeight: '600',
  },
  closeHit: {
    width: 48,
    height: 48,
    alignItems: 'center',
    justifyContent: 'center',
  },
  closeCircle: {
    width: 32,
    height: 32,
    borderRadius: 16,
    alignItems: 'center',
    justifyContent: 'center',
  },
  scroll: {
    flexShrink: 1,
  },
  fullScroll: {
    flex: 1,
  },
  content: {
    gap: 12,
    paddingHorizontal: 16,
    paddingTop: 12,
    paddingBottom: 24,
  },
  fixedFooter: {
    position: 'absolute',
    bottom: 0,
    width: '100%',
  },
  footer: {
    flexShrink: 0,
    paddingHorizontal: 16,
    paddingTop: 12,
    paddingBottom: 12,
    borderTopWidth: StyleSheet.hairlineWidth,
  },
});
