import { StyleSheet, View } from 'react-native';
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

/** 顶部浮动胶囊轻提示：深浅色均采用低眩光暗墨底配语义圆点，覆盖于内容之上不引起版面跳动。 */
export function ToastPill({ message, tone = 'neutral', textPrefix }: ToastPillProps) {
  const colors = useTheme();
  const { top } = useSafeAreaInsets();

  const dotColor =
    tone === 'success'
      ? Colors.dark.success
      : tone === 'warning'
        ? Colors.dark.comment
        : tone === 'error'
          ? Colors.dark.danger
          : colors.toastText;

  return (
    <View pointerEvents="none" style={[styles.wrap, { top: top + 10 }]}>
      {message ? (
        <Animated.View
          entering={FadeInUp.duration(220)}
          exiting={FadeOutUp.duration(180)}
          accessibilityLiveRegion="polite"
          accessibilityRole="alert"
          style={[
            styles.pill,
            { backgroundColor: colors.toastBackground, borderColor: colors.toastBorder },
          ]}>
          {!textPrefix && <View style={[styles.dot, { backgroundColor: dotColor }]} />}
          <ThemedText style={[styles.text, { color: colors.toastText }]}>
            {textPrefix ? `${textPrefix}${message}` : message}
          </ThemedText>
        </Animated.View>
      ) : null}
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
    borderWidth: StyleSheet.hairlineWidth,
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
