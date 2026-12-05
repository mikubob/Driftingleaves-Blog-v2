import type { ReactNode } from 'react';
import {
  ActivityIndicator,
  Pressable,
  StyleSheet,
  type PressableProps,
  type StyleProp,
  type ViewStyle,
} from 'react-native';
import Animated, {
  Easing,
  useAnimatedStyle,
  useSharedValue,
  withSequence,
  withSpring,
  withTiming,
} from 'react-native-reanimated';

import { ThemedText } from '@/components/themed-text';
import { Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';

const AnimatedPressable = Animated.createAnimatedComponent(Pressable);

type PressableScaleProps = Omit<PressableProps, 'style'> & {
  style?: StyleProp<ViewStyle>;
  reboundScale?: number;
  pressedScale?: number;
  /** 禁用时是否降低透明度；当前高亮节点等无需置灰的场景可关闭。 */
  dimWhenDisabled?: boolean;
  children: ReactNode;
};

/** 按压回弹交互容器：按下缩至 96%，松手轻弹至 103% 再落回 100%。 */
export function PressableScale({
  style,
  disabled,
  dimWhenDisabled = true,
  pressedScale = 0.96,
  reboundScale = 1.03,
  onPressIn,
  onPressOut,
  children,
  ...rest
}: PressableScaleProps) {
  const scale = useSharedValue(1);

  const animatedStyle = useAnimatedStyle(() => ({
    transform: [{ scale: scale.value }],
  }));

  return (
    <AnimatedPressable
      {...rest}
      disabled={disabled}
      onPressIn={(event) => {
        if (!disabled) {
          scale.set(withTiming(pressedScale, { duration: 95, easing: Easing.out(Easing.quad) }));
        }
        onPressIn?.(event);
      }}
      onPressOut={(event) => {
        if (!disabled) {
          scale.set(
            withSequence(
              withTiming(reboundScale, { duration: 120, easing: Easing.out(Easing.cubic) }),
              withSpring(1, { damping: 16, stiffness: 320, mass: 0.7 }),
            ),
          );
        } else {
          scale.set(withTiming(1, { duration: 100 }));
        }
        onPressOut?.(event);
      }}
      style={[animatedStyle, style, disabled && dimWhenDisabled && styles.disabled]}>
      {children}
    </AnimatedPressable>
  );
}

type ActionButtonProps = {
  label: string;
  onPress?: () => void;
  variant?: 'primary' | 'secondary' | 'danger' | 'ghost';
  disabled?: boolean;
  loading?: boolean;
  leading?: ReactNode;
  trailing?: ReactNode;
  style?: StyleProp<ViewStyle>;
  accessibilityLabel?: string;
};

/** 统一主/次/危险操作按钮，最小触控高度 48dp、支持大字换行并内置按压回弹。 */
export function ActionButton({
  label,
  onPress,
  variant = 'primary',
  disabled = false,
  loading = false,
  leading,
  trailing,
  style,
  accessibilityLabel,
}: ActionButtonProps) {
  const colors = useTheme();
  const isDisabled = disabled || loading;

  const containerStyle: ViewStyle =
    variant === 'primary'
      ? { backgroundColor: colors.text, borderWidth: 0 }
      : variant === 'secondary'
        ? { backgroundColor: colors.surface, borderWidth: 1, borderColor: colors.border }
        : variant === 'danger'
          ? { backgroundColor: colors.dangerSoft, borderWidth: 1, borderColor: colors.dangerBorder }
          : { backgroundColor: 'transparent', borderWidth: 0 };

  const textColor =
    variant === 'primary'
      ? colors.textOnPrimary
      : variant === 'danger'
        ? colors.danger
        : colors.text;

  return (
    <PressableScale
      accessibilityRole="button"
      accessibilityLabel={accessibilityLabel ?? label}
      accessibilityState={{ disabled: isDisabled, busy: loading }}
      disabled={isDisabled}
      onPress={onPress}
      style={[styles.button, containerStyle, style]}>
      {loading ? <ActivityIndicator size="small" color={textColor} /> : leading}
      <ThemedText style={[styles.buttonLabel, { color: textColor }]} numberOfLines={2}>
        {label}
      </ThemedText>
      {!loading && trailing}
    </PressableScale>
  );
}

const styles = StyleSheet.create({
  disabled: {
    opacity: 0.45,
  },
  button: {
    minHeight: 48,
    minWidth: 48,
    paddingHorizontal: 14,
    paddingVertical: 10,
    borderRadius: Radii.control,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 8,
  },
  buttonLabel: {
    fontSize: 15,
    lineHeight: 20,
    fontWeight: '600',
    textAlign: 'center',
    flexShrink: 1,
  },
});
