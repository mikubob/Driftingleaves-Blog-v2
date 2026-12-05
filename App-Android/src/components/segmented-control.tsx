import { Pressable, StyleSheet, useColorScheme, View } from 'react-native';

import { ThemedText } from '@/components/themed-text';
import { cardShadow, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';

export type SegmentOption<T extends string> = {
  value: T;
  label: string;
  count?: string;
  accessibilityLabel?: string;
};

function formatBadgeCount(raw: string) {
  if (/^\d+$/.test(raw) && (raw.length > 3 || Number(raw) > 999)) {
    return '999+';
  }
  return raw;
}

/** 苹果风格分段控制器：浅灰槽底与高亮浮起卡片滑块，右侧可承载橙色待审数。 */
export function SegmentedControl<T extends string>({
  options,
  value,
  onChange,
}: {
  options: SegmentOption<T>[];
  value: T;
  onChange: (next: T) => void;
}) {
  const colors = useTheme();
  const isDark = useColorScheme() === 'dark';

  return (
    <View style={[styles.track, { backgroundColor: colors.backgroundElement }]}>
      {options.map((option) => {
        const active = option.value === value;
        const showCount = option.count !== undefined && option.count !== '';
        const hasPending = showCount && option.count !== '0';
        return (
          <Pressable
            key={option.value}
            accessibilityRole="tab"
            accessibilityLabel={option.accessibilityLabel ?? option.label}
            accessibilityState={{ selected: active }}
            onPress={() => onChange(option.value)}
            style={[
              styles.item,
              active && [
                styles.activeItem,
                { backgroundColor: colors.surface, borderColor: colors.hairline },
                cardShadow(isDark),
              ],
            ]}>
            <ThemedText
              themeColor={active ? 'text' : 'textSecondary'}
              style={[styles.label, active && styles.activeLabel]}
              numberOfLines={1}>
              {option.label}
            </ThemedText>
            {showCount && (
              <View
                style={[
                  styles.countPill,
                  {
                    backgroundColor: hasPending ? colors.commentSoft : colors.backgroundElement,
                  },
                ]}>
                <ThemedText
                  themeColor={hasPending ? 'comment' : 'textMuted'}
                  style={styles.countText}
                  numberOfLines={1}>
                  {formatBadgeCount(option.count!)}
                </ThemedText>
              </View>
            )}
          </Pressable>
        );
      })}
    </View>
  );
}

const styles = StyleSheet.create({
  track: {
    flexDirection: 'row',
    padding: 3,
    borderRadius: 13,
    gap: 4,
  },
  item: {
    flex: 1,
    minHeight: 48,
    borderRadius: Radii.inner,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 6,
    paddingHorizontal: 10,
  },
  activeItem: {
    borderWidth: StyleSheet.hairlineWidth,
  },
  label: {
    fontSize: 14,
    lineHeight: 19,
    fontWeight: '500',
    flexShrink: 1,
  },
  activeLabel: {
    fontWeight: '600',
  },
  countPill: {
    paddingHorizontal: 6,
    paddingVertical: 1,
    borderRadius: Radii.pill,
    flexShrink: 0,
  },
  countText: {
    fontSize: 11,
    lineHeight: 15,
    fontWeight: '700',
    fontVariant: ['tabular-nums'],
  },
});
