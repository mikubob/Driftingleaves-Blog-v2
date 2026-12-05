import { StyleSheet, useColorScheme, View } from 'react-native';
import Animated, { FadeInUp, FadeOutUp } from 'react-native-reanimated';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { ThemedText } from '@/components/themed-text';
import { Colors } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';

export type ToastTone = 'neutral' | 'success' | 'warning' | 'error';

type ToastPillProps = {
  message?: string;
  tone?: ToastTone;
  /** 可选文本前缀，兼容依赖特定符号前缀的自动化校验。 */
  textPrefix?: string;
};

/** 顶部浮动胶囊提示：深墨反白底配高对比语义圆点，覆盖于内容之上不引起版面跳动。 */
export function ToastPill({ message, tone = 'neutral', textPrefix }: ToastPillProps) {
  const colors = useTheme();
  const isDark = useColorScheme() === 'dark';
  const { top } = useSafeAreaInsets();

  if (!message) return null;

  // 反色胶囊在深色模式下是浅灰白底，采用浅色语义色保持圆点对比度。
  const dotColor =
    tone === 'success'
      ? isDark
        ? Colors.light.success
        : Colors.dark.success
      : tone === 'warning'
        ? isDark
          ? Colors.light.comment
          : Colors.dark.comment
        : tone === 'error'
          ? isDark
            ? Colors.light.danger
            : Colors.dark.danger
          : colors.textOnPrimary;

  return (
    <View pointerEvents="none" style={[styles.wrap, { top: top + 10 }]}>
      <Animated.View
        entering={FadeInUp.duration(220)}
        exiting={FadeOutUp.duration(180)}
        accessibilityLiveRegion="polite"
        accessibilityRole="alert"
        style={[styles.pill, { backgroundColor: colors.text }]}>
        {!textPrefix && <View style={[styles.dot, { backgroundColor: dotColor }]} />}
        <ThemedText themeColor="textOnPrimary" style={styles.text}>
          {textPrefix ? `${textPrefix}${message}` : message}
        </ThemedText>
      </Animated.View>
    </View>
  );
}

const styles = StyleSheet.create({
  wrap: {
    position: 'absolute',
    left: 16,
    right: 16,
    zIndex: 80,
    alignItems: 'center',
  },
  pill: {
    maxWidth: '100%',
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
    paddingVertical: 10,
    paddingHorizontal: 15,
    borderRadius: 999,
    shadowColor: '#000000',
    shadowOpacity: 0.22,
    shadowRadius: 14,
    shadowOffset: { width: 0, height: 6 },
    elevation: 6,
  },
  dot: {
    width: 7,
    height: 7,
    borderRadius: 99,
    flexShrink: 0,
  },
  text: {
    fontSize: 13,
    lineHeight: 18,
    fontWeight: '600',
    flexShrink: 1,
  },
});
