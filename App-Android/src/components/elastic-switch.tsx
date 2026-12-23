import { useEffect } from 'react';
import { Pressable, StyleSheet } from 'react-native';
import Animated, {
  Easing,
  interpolateColor,
  useAnimatedStyle,
  useSharedValue,
  withSequence,
  withSpring,
  withTiming,
} from 'react-native-reanimated';

import { useTheme } from '@/hooks/use-theme';
import { hapticSelection } from '@/lib/haptics';

type ElasticSwitchProps = {
  value: boolean;
  onValueChange: (next: boolean) => void;
  disabled?: boolean;
  accessibilityLabel: string;
};

const TRACK_WIDTH = 48;
const TRACK_HEIGHT = 28;
const KNOB_SIZE = 22;
const TRAVEL = TRACK_WIDTH - KNOB_SIZE - 6;

/**
 * 弹性开关
 * 切换状态时滑块沿移动方向伸展，到达目标位置后恢复圆形。
 */
export function ElasticSwitch({ value, onValueChange, disabled = false, accessibilityLabel }: ElasticSwitchProps) {
  const colors = useTheme();
  const isDark = colors.isDark;
  const progress = useSharedValue(value ? 1 : 0);
  const scaleX = useSharedValue(1);
  const scaleY = useSharedValue(1);
  const offTrack = isDark ? '#303030' : colors.border;
  const onTrack = isDark && disabled ? '#819477' : colors.success;
  const offKnob = disabled ? colors.textSecondary : colors.text;

  useEffect(() => {
    progress.set(withTiming(value ? 1 : 0, { duration: 240, easing: Easing.out(Easing.cubic) }));
  }, [progress, value]);

  const trackStyle = useAnimatedStyle(() => ({
    backgroundColor: interpolateColor(progress.value, [0, 1], [offTrack, onTrack]),
    borderColor: isDark
      ? interpolateColor(progress.value, [0, 1], [colors.inputBorder, onTrack])
      : 'transparent',
  }));

  const knobStyle = useAnimatedStyle(() => ({
    backgroundColor: isDark
      ? interpolateColor(progress.value, [0, 1], [offKnob, colors.background])
      : colors.surface,
    transform: [
      { translateX: progress.value * TRAVEL },
      { scaleX: scaleX.value },
      { scaleY: scaleY.value },
    ],
  }));

  function toggle() {
    if (disabled) return;
    hapticSelection();
    scaleX.set(
      withSequence(
        withTiming(1.38, { duration: 110, easing: Easing.out(Easing.quad) }),
        withTiming(0.94, { duration: 90, easing: Easing.inOut(Easing.quad) }),
        withSpring(1, { damping: 14, stiffness: 320 }),
      ),
    );
    scaleY.set(
      withSequence(
        withTiming(0.86, { duration: 110, easing: Easing.out(Easing.quad) }),
        withTiming(1.04, { duration: 90, easing: Easing.inOut(Easing.quad) }),
        withSpring(1, { damping: 14, stiffness: 320 }),
      ),
    );
    onValueChange(!value);
  }

  return (
    <Pressable
      accessibilityRole="switch"
      accessibilityLabel={accessibilityLabel}
      accessibilityState={{ checked: value, disabled }}
      disabled={disabled}
      onPress={toggle}
      style={[styles.hitTarget, disabled && !isDark && styles.disabled]}>
      <Animated.View style={[styles.track, isDark && styles.darkTrack, trackStyle]}>
        <Animated.View style={[styles.knob, knobStyle]} />
      </Animated.View>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  hitTarget: {
    minWidth: 48,
    minHeight: 48,
    alignItems: 'flex-end',
    justifyContent: 'center',
  },
  disabled: {
    opacity: 0.45,
  },
  track: {
    width: TRACK_WIDTH,
    height: TRACK_HEIGHT,
    borderRadius: TRACK_HEIGHT / 2,
    padding: 3,
    justifyContent: 'center',
  },
  darkTrack: {
    borderWidth: 1,
    padding: 2,
  },
  knob: {
    width: KNOB_SIZE,
    height: KNOB_SIZE,
    borderRadius: KNOB_SIZE / 2,
    shadowColor: '#000000',
    shadowOpacity: 0.18,
    shadowRadius: 4,
    shadowOffset: { width: 0, height: 1 },
    elevation: 2,
  },
});
