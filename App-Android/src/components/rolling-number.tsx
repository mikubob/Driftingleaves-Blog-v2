import { useEffect, useRef, useState } from 'react';
import type { StyleProp, TextStyle } from 'react-native';

import { ThemedText } from '@/components/themed-text';
import type { ThemeColor } from '@/constants/theme';

type RollingNumberProps = {
  value: string;
  style?: StyleProp<TextStyle>;
  themeColor?: ThemeColor;
  duration?: number;
};

/** 减速滚动数字组件：从当前显示值平滑过渡到目标值，无首帧闪跳，使用等宽数字。 */
export function RollingNumber({ value, style, themeColor, duration = 420 }: RollingNumberProps) {
  const isSafeNumeric = /^\d+$/.test(value) && Number(value) <= Number.MAX_SAFE_INTEGER;
  const target = isSafeNumeric ? Number(value) : null;
  const [displayed, setDisplayed] = useState(value);
  const currentNumRef = useRef<number | null>(target);

  useEffect(() => {
    if (target === null) {
      currentNumRef.current = null;
      const frame = requestAnimationFrame(() => setDisplayed(value));
      return () => cancelAnimationFrame(frame);
    }

    const from = currentNumRef.current ?? target;
    if (from === target) {
      const frame = requestAnimationFrame(() => setDisplayed(value));
      return () => cancelAnimationFrame(frame);
    }

    let frame = 0;
    const start = Date.now();
    const tick = () => {
      const ratio = Math.min(1, (Date.now() - start) / duration);
      // ease-out 减速曲线，临近目标值时逐渐放缓。
      const eased = 1 - Math.pow(1 - ratio, 3);
      const current = Math.round(from + (target - from) * eased);
      currentNumRef.current = ratio >= 1 ? target : current;
      setDisplayed(ratio >= 1 ? value : String(current));
      if (ratio < 1) {
        frame = requestAnimationFrame(tick);
      }
    };
    frame = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(frame);
  }, [duration, target, value]);

  return (
    <ThemedText
      themeColor={themeColor}
      accessibilityLabel={value}
      style={[{ fontVariant: ['tabular-nums'] }, style]}>
      {target === null ? value : displayed}
    </ThemedText>
  );
}
