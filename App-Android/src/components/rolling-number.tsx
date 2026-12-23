import { useEffect, useRef, useState } from 'react';
import type { StyleProp, TextStyle } from 'react-native';

import { ThemedText } from '@/components/themed-text';
import type { ThemeColor } from '@/constants/theme';

type RollingNumberProps = {
  value: string;
  style?: StyleProp<TextStyle>;
  themeColor?: ThemeColor;
};

/**
 * 滚动计数
 * 用大整数保存当前值和目标值，中途更新时从当前显示值继续过渡。
 */
export function RollingNumber({ value, style, themeColor }: RollingNumberProps) {
  const plain = value.replace(/,/g, '');
  const hasCommas = value.includes(',');
  const target = /^\d+$/.test(plain) ? BigInt(plain) : null;
  const [displayed, setDisplayed] = useState(value);
  const currentNumRef = useRef<bigint | null>(target);
  const hadNonNumericRef = useRef(target === null);

  useEffect(() => {
    if (target === null) {
      currentNumRef.current = null;
      hadNonNumericRef.current = true;
      const frame = requestAnimationFrame(() => setDisplayed(value));
      return () => cancelAnimationFrame(frame);
    }

    const from = currentNumRef.current ?? (hadNonNumericRef.current ? 0n : target);
    hadNonNumericRef.current = false;
    if (from === target) {
      currentNumRef.current = target;
      const frame = requestAnimationFrame(() => setDisplayed(value));
      return () => cancelAnimationFrame(frame);
    }

    let frame = 0;
    const duration = 420;
    const start = Date.now();
    const tick = () => {
      const ratio = Math.min(1, (Date.now() - start) / duration);
      // ease-out 减速曲线，临近目标值时逐渐放缓。
      const scale = 1_000_000n;
      const eased = BigInt(Math.round((1 - Math.pow(1 - ratio, 3)) * 1_000_000));
      const current = (from * (scale - eased) + target * eased + scale / 2n) / scale;
      currentNumRef.current = ratio >= 1 ? target : current;
      setDisplayed(ratio >= 1 ? value : hasCommas ? current.toLocaleString('en-US') : String(current));
      if (ratio < 1) {
        frame = requestAnimationFrame(tick);
      }
    };
    frame = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(frame);
  }, [hasCommas, target, value]);

  return (
    <ThemedText
      themeColor={themeColor}
      accessibilityLabel={value}
      style={[{ fontVariant: ['tabular-nums'] }, style]}>
      {target === null ? value : displayed}
    </ThemedText>
  );
}
