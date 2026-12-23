import { useEffect } from 'react';
import type { DimensionValue } from 'react-native';
import Animated, {
  cancelAnimation,
  Easing,
  useAnimatedStyle,
  useSharedValue,
  withRepeat,
  withSequence,
  withTiming,
} from 'react-native-reanimated';

import { useTheme } from '@/hooks/use-theme';

type SkeletonBoxProps = {
  width: DimensionValue;
  height: number;
  radius?: number;
};

/**
 * 加载占位条
 * 使用指定宽高保留内容位置，加载期间循环改变透明度。
 */
export function SkeletonBox({ width, height, radius = 8 }: SkeletonBoxProps) {
  const colors = useTheme();
  const opacity = useSharedValue(0.45);

  useEffect(() => {
    opacity.value = withRepeat(
      withSequence(
        withTiming(0.92, { duration: 680, easing: Easing.inOut(Easing.ease) }),
        withTiming(0.45, { duration: 680, easing: Easing.inOut(Easing.ease) }),
      ),
      -1,
      false,
    );
    return () => cancelAnimation(opacity);
  }, [opacity]);

  const animatedStyle = useAnimatedStyle(() => ({
    opacity: opacity.value,
  }));

  return (
    <Animated.View
      accessible={false}
      style={[
        {
          width,
          height,
          borderRadius: radius,
          backgroundColor: colors.isDark ? '#565656' : colors.backgroundElement,
        },
        animatedStyle,
      ]}
    />
  );
}
