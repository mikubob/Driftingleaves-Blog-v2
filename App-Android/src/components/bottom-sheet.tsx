import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react';
import {
  KeyboardAvoidingView,
  Modal,
  PanResponder,
  Pressable,
  ScrollView,
  StyleSheet,
  useWindowDimensions,
  View,
} from 'react-native';
import Animated, {
  Easing,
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
import { hapticLight } from '@/lib/haptics';

type BottomSheetProps = {
  title: string;
  headerAction?: ReactNode;
  close: () => void;
  children: ReactNode;
  footer?: ReactNode;
  dismissDisabled?: boolean;
  /** 紧凑确认抽屉按内容自适应高度，长内容抽屉默认支持半屏/全屏双停靠点。 */
  compact?: boolean;
  /** 抽屉打开期间需要浮于遮罩之上的轻提示消息。 */
  toast?: { message?: string; tone?: ToastTone };
};

/** 苹果风格底部抽屉：独立遮罩淡入 + 100% 不透明抽屉主体上滑，支持跟手拖拽、键盘避让与半屏/全屏停靠。 */
export function BottomSheet({ title, headerAction, close, children, footer, dismissDisabled = false, compact = false, toast }: BottomSheetProps) {
  const colors = useTheme();
  const insets = useSafeAreaInsets();
  const { height } = useWindowDimensions();
  const [expanded, setExpanded] = useState(false);
  const [dismissing, setDismissing] = useState(false);
  const closing = useSharedValue(false);
  const scrimOpacity = useSharedValue(0);
  const translateY = useSharedValue(height);
  const sheetHeight = useSharedValue(Math.round(height * 0.66));

  useEffect(() => {
    scrimOpacity.set(withTiming(1, { duration: 200, easing: Easing.out(Easing.quad) }));
    translateY.set(withSpring(0, { damping: 24, stiffness: 260, mass: 0.85 }));
  }, [scrimOpacity, translateY]);

  useEffect(() => {
    if (compact) return;
    const targetHeight = Math.round(height * (expanded ? 0.9 : 0.66));
    sheetHeight.set(withSpring(targetHeight, { damping: 24, stiffness: 260, mass: 0.85 }));
  }, [compact, expanded, height, sheetHeight]);

  const dismiss = useCallback(() => {
    if (dismissDisabled || closing.get()) return;
    closing.set(true);
    setDismissing(true);
    scrimOpacity.set(withTiming(0, { duration: 160, easing: Easing.in(Easing.quad) }));
    translateY.set(
      withTiming(height, { duration: 180, easing: Easing.in(Easing.cubic) }, (finished) => {
        'worklet';
        if (finished) {
          scheduleOnRN(close);
        }
      }),
    );
  }, [close, closing, dismissDisabled, height, scrimOpacity, translateY]);

  const scrimStyle = useAnimatedStyle(() => ({
    opacity: scrimOpacity.value,
  }));

  const panelStyle = useAnimatedStyle(() => ({
    transform: [{ translateY: translateY.value }],
    ...(compact ? {} : { height: sheetHeight.value }),
  }));

  const panResponder = useMemo(
    () =>
      PanResponder.create({
        onMoveShouldSetPanResponder: (_, gesture) =>
          !dismissDisabled && !dismissing && !closing.get() && Math.abs(gesture.dy) > 8,
        onPanResponderMove: (_, gesture) => {
          if (closing.get()) return;
          if (gesture.dy > 0) {
            translateY.set(gesture.dy);
          } else if (!compact) {
            translateY.set(Math.max(-28, gesture.dy * 0.25));
          }
        },
        onPanResponderRelease: (_, { dy, vy }) => {
          if (closing.get()) return;
          if (dismissDisabled || dismissing) {
            translateY.set(withSpring(0, { damping: 24, stiffness: 280 }));
            return;
          }
          if (!compact && dy < -35) {
            if (!expanded) hapticLight();
            setExpanded(true);
            translateY.set(withSpring(0, { damping: 24, stiffness: 280 }));
            return;
          }
          if (!compact && expanded) {
            if (dy > height * 0.45 || (vy > 1.5 && dy > 160)) {
              dismiss();
              return;
            }
            if (dy > 45) {
              hapticLight();
              setExpanded(false);
            }
            translateY.set(withSpring(0, { damping: 24, stiffness: 280 }));
            return;
          }
          const dismissThreshold = Math.min(200, height * 0.25);
          if (dy > dismissThreshold || (vy > 1.1 && dy > 60)) {
            dismiss();
            return;
          }
          translateY.set(withSpring(0, { damping: 24, stiffness: 280 }));
        },
        onPanResponderTerminate: () => {
          if (closing.get()) return;
          translateY.set(withSpring(0, { damping: 24, stiffness: 280 }));
        },
      }),
    [closing, compact, dismiss, dismissDisabled, dismissing, expanded, height, translateY],
  );

  const heightStyle = compact ? styles.compactSheet : undefined;

  return (
    <Modal transparent animationType="none" statusBarTranslucent onRequestClose={dismiss}>
      <KeyboardAvoidingView behavior="padding" style={styles.overlay}>
        <Animated.View style={[StyleSheet.absoluteFill, { backgroundColor: colors.scrim }, scrimStyle]}>
          <Pressable accessible={false} disabled={dismissDisabled || dismissing} style={StyleSheet.absoluteFill} onPress={dismiss} />
        </Animated.View>
        <Animated.View
          pointerEvents={dismissing ? 'none' : 'auto'}
          style={[
            styles.sheetFrame,
            heightStyle,
            { backgroundColor: colors.sheet, borderTopColor: colors.hairline },
            panelStyle,
          ]}>
          <View
            style={[
              compact ? styles.compactInner : styles.fullInner,
              { paddingBottom: insets.bottom, paddingLeft: insets.left, paddingRight: insets.right },
            ]}
            accessibilityViewIsModal>
            <View {...panResponder.panHandlers} style={[styles.dragRegion, { borderBottomColor: colors.hairline }]}>
              <Pressable
                accessibilityRole="button"
                accessibilityLabel={compact ? '关闭抽屉' : expanded ? '缩小抽屉' : '展开抽屉'}
                accessibilityState={{ disabled: dismissDisabled || dismissing }}
                hitSlop={{ top: 12, bottom: 16, left: 24, right: 24 }}
                disabled={dismissDisabled || dismissing}
                onPress={() => {
                  if (compact) dismiss();
                  else {
                    hapticLight();
                    setExpanded((current) => !current);
                  }
                }}
                style={styles.handleRow}>
                <View style={[styles.handle, { backgroundColor: colors.textMuted }]} />
              </Pressable>
              <View style={styles.headerRow}>
                <ThemedText accessibilityRole="header" type="heading" style={styles.heading}>
                  {title}
                </ThemedText>
                {headerAction}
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
              </View>
            </View>
            <ScrollView
              style={styles.scroll}
              keyboardShouldPersistTaps="handled"
              contentContainerStyle={styles.content}
              showsVerticalScrollIndicator={false}>
              {children}
            </ScrollView>
            {footer && <View style={[styles.footer, { borderTopColor: colors.hairline }]}>{footer}</View>}
          </View>
        </Animated.View>
      </KeyboardAvoidingView>
      {toast ? <ToastPill message={toast.message} tone={toast.tone} /> : null}
    </Modal>
  );
}

const styles = StyleSheet.create({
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
  fullInner: {
    flex: 1,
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
    paddingTop: 10,
    paddingBottom: 6,
    alignItems: 'center',
    justifyContent: 'center',
  },
  handle: {
    width: 38,
    height: 4.5,
    borderRadius: 99,
    opacity: 0.35,
  },
  headerRow: {
    minHeight: 48,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingLeft: 18,
    paddingRight: 6,
    gap: 8,
  },
  heading: {
    flex: 1,
    fontSize: 17,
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
    width: 30,
    height: 30,
    borderRadius: 15,
    alignItems: 'center',
    justifyContent: 'center',
  },
  scroll: {
    flexShrink: 1,
  },
  content: {
    gap: 14,
    paddingHorizontal: 18,
    paddingTop: 16,
    paddingBottom: 24,
  },
  footer: {
    flexShrink: 0,
    paddingHorizontal: 18,
    paddingTop: 10,
    paddingBottom: 12,
    borderTopWidth: StyleSheet.hairlineWidth,
  },
});
