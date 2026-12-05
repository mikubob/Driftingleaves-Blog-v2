import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react';
import {
  KeyboardAvoidingView,
  Modal,
  PanResponder,
  Pressable,
  ScrollView,
  StyleSheet,
  View,
} from 'react-native';
import Animated, {
  Easing,
  useAnimatedStyle,
  useSharedValue,
  withSpring,
  withTiming,
} from 'react-native-reanimated';
import { SafeAreaView } from 'react-native-safe-area-context';
import { scheduleOnRN } from 'react-native-worklets';

import { ThemedText } from '@/components/themed-text';
import { Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';

type BottomSheetProps = {
  title: string;
  close: () => void;
  children: ReactNode;
  /** 紧凑确认抽屉按内容自适应高度，长内容抽屉默认支持半屏/全屏双停靠点。 */
  compact?: boolean;
};

/** 苹果风格底部抽屉：独立遮罩淡入 + 100% 不透明抽屉主体上滑，支持跟手拖拽、键盘避让与半屏/全屏停靠。 */
export function BottomSheet({ title, close, children, compact = false }: BottomSheetProps) {
  const colors = useTheme();
  const [expanded, setExpanded] = useState(false);
  const closing = useSharedValue(false);
  const scrimOpacity = useSharedValue(0);
  const translateY = useSharedValue(420);

  useEffect(() => {
    scrimOpacity.set(withTiming(1, { duration: 200, easing: Easing.out(Easing.quad) }));
    translateY.set(withSpring(0, { damping: 24, stiffness: 260, mass: 0.85 }));
  }, [scrimOpacity, translateY]);

  const dismiss = useCallback(() => {
    if (closing.get()) return;
    closing.set(true);
    scrimOpacity.set(withTiming(0, { duration: 160, easing: Easing.in(Easing.quad) }));
    translateY.set(
      withTiming(440, { duration: 180, easing: Easing.in(Easing.cubic) }, (finished) => {
        'worklet';
        if (finished) {
          scheduleOnRN(close);
        }
      }),
    );
  }, [close, closing, scrimOpacity, translateY]);

  const scrimStyle = useAnimatedStyle(() => ({
    opacity: scrimOpacity.value,
  }));

  const panelStyle = useAnimatedStyle(() => ({
    transform: [{ translateY: translateY.value }],
  }));

  const panResponder = useMemo(
    () =>
      PanResponder.create({
        onMoveShouldSetPanResponder: (_, gesture) => Math.abs(gesture.dy) > 8,
        onPanResponderMove: (_, gesture) => {
          if (gesture.dy > 0) {
            translateY.set(gesture.dy);
          } else if (!compact) {
            translateY.set(Math.max(-28, gesture.dy * 0.25));
          }
        },
        onPanResponderRelease: (_, { dy }) => {
          if (!compact && dy < -35) {
            setExpanded(true);
            translateY.set(withSpring(0, { damping: 24, stiffness: 280 }));
            return;
          }
          if (dy > 140 || (dy > 55 && (compact || !expanded))) {
            dismiss();
            return;
          }
          if (!compact && dy > 45 && expanded) {
            setExpanded(false);
          }
          translateY.set(withSpring(0, { damping: 24, stiffness: 280 }));
        },
        onPanResponderTerminate: () => {
          translateY.set(withSpring(0, { damping: 24, stiffness: 280 }));
        },
      }),
    [compact, dismiss, expanded, translateY],
  );

  const heightStyle = compact
    ? styles.compactSheet
    : { height: (expanded ? '90%' : '66%') as '90%' | '66%' };

  return (
    <Modal transparent animationType="none" statusBarTranslucent onRequestClose={dismiss}>
      <KeyboardAvoidingView behavior="padding" style={styles.overlay}>
        <Animated.View style={[StyleSheet.absoluteFill, { backgroundColor: colors.scrim }, scrimStyle]}>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="关闭抽屉"
            style={StyleSheet.absoluteFill}
            onPress={dismiss}
          />
        </Animated.View>
        <Animated.View
          style={[
            styles.sheetFrame,
            heightStyle,
            { backgroundColor: colors.sheet, borderTopColor: colors.hairline },
            panelStyle,
          ]}>
          <SafeAreaView
            edges={['bottom', 'left', 'right']}
            style={compact ? styles.compactInner : styles.fullInner}
            accessibilityViewIsModal>
            <View {...panResponder.panHandlers} style={[styles.dragRegion, { borderBottomColor: colors.hairline }]}>
              <Pressable
                accessibilityRole="button"
                accessibilityLabel={compact ? '下滑关闭抽屉' : expanded ? '缩小抽屉' : '展开抽屉'}
                onPress={() => {
                  if (!compact) setExpanded((current) => !current);
                }}
                style={styles.handleRow}>
                <View style={[styles.handle, { backgroundColor: colors.textMuted }]} />
              </Pressable>
              <View style={styles.headerRow}>
                <ThemedText accessibilityRole="header" type="heading" style={styles.heading}>
                  {title}
                </ThemedText>
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel="关闭"
                  onPress={dismiss}
                  style={styles.closeHit}>
                  <View style={[styles.closeCircle, { backgroundColor: colors.backgroundElement }]}>
                    <SymbolView
                      name={{ ios: 'xmark', android: 'close' }}
                      size={15}
                      tintColor={colors.textSecondary}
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
          </SafeAreaView>
        </Animated.View>
      </KeyboardAvoidingView>
    </Modal>
  );
}

const styles = StyleSheet.create({
  overlay: {
    flex: 1,
    justifyContent: 'flex-end',
  },
  sheetFrame: {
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
    paddingTop: 10,
    paddingBottom: 2,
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
});
