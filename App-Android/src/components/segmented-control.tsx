import { useEffect, useState } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';
import Animated, { useAnimatedStyle, useSharedValue, withSpring } from 'react-native-reanimated';

import { ThemedText } from '@/components/themed-text';
import { cardShadow, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { hapticSelection } from '@/lib/haptics';

export type SegmentOption<T extends string> = {
  value: T;
  label: string;
  count?: string;
  accessibilityLabel?: string;
};

const TRACK_PADDING = 3;
const SEGMENT_GAP = 4;

function formatBadgeCount(raw: string) {
  if (/^\d+$/.test(raw) && (raw.length > 3 || Number(raw) > 999)) {
    return '999+';
  }
  return raw;
}

/** 苹果风格分段控制器：浅灰槽底与弹簧滑动浮起卡片滑块，右侧可承载橙色待审数。 */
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
  const isDark = colors.isDark;
  const selectedColors = isDark
    ? { backgroundColor: '#505050', borderColor: colors.selectionIndicator }
    : { backgroundColor: colors.surface, borderColor: colors.hairline };
  const [trackWidth, setTrackWidth] = useState(0);
  const activeIndex = Math.max(
    0,
    options.findIndex((option) => option.value === value),
  );
  const segmentWidth =
    trackWidth > 0 && options.length > 0
      ? (trackWidth - TRACK_PADDING * 2 - SEGMENT_GAP * (options.length - 1)) / options.length
      : 0;

  const translateX = useSharedValue(0);
  const initialized = useSharedValue(false);

  useEffect(() => {
    if (segmentWidth <= 0) return;
    const target = activeIndex * (segmentWidth + SEGMENT_GAP);
    if (!initialized.get()) {
      initialized.set(true);
      translateX.set(target);
      return;
    }
    translateX.set(withSpring(target, { damping: 22, stiffness: 280, mass: 0.72 }));
  }, [activeIndex, initialized, segmentWidth, translateX]);

  const thumbStyle = useAnimatedStyle(() => ({
    transform: [{ translateX: translateX.value }],
  }));

  return (
    <View
      accessibilityRole="tablist"
      onLayout={(event) => setTrackWidth(event.nativeEvent.layout.width)}
      style={[styles.track, { backgroundColor: colors.backgroundElement }]}>
      {segmentWidth > 0 && (
        <Animated.View
          pointerEvents="none"
          style={[
            styles.thumb,
            { width: segmentWidth },
            selectedColors,
            cardShadow(isDark),
            thumbStyle,
          ]}
        />
      )}
      {options.map((option) => {
        const active = option.value === value;
        const showCount = option.count !== undefined && option.count !== '';
        const hasPending = showCount && option.count !== '0';
        const defaultLabel = showCount ? `${option.label}，${option.count} 条` : option.label;
        return (
          <Pressable
            key={option.value}
            accessibilityRole="tab"
            accessibilityLabel={option.accessibilityLabel ?? defaultLabel}
            accessibilityState={{ selected: active }}
            onPress={() => {
              if (!active) {
                hapticSelection();
                onChange(option.value);
              }
            }}
            style={({ pressed }) => [
              styles.item,
              segmentWidth === 0 &&
                active && [
                  styles.activeItem,
                  selectedColors,
                  cardShadow(isDark),
                ],
              pressed && styles.pressedItem,
            ]}>
            <ThemedText
              themeColor={active ? (isDark ? 'text' : 'info') : 'textSecondary'}
              style={[styles.label, active && styles.activeLabel]}
              numberOfLines={2}>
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
    padding: TRACK_PADDING,
    borderRadius: 13,
    gap: SEGMENT_GAP,
    position: 'relative',
  },
  thumb: {
    position: 'absolute',
    top: TRACK_PADDING,
    bottom: TRACK_PADDING,
    left: TRACK_PADDING,
    borderRadius: Radii.inner,
    borderWidth: StyleSheet.hairlineWidth,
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
  pressedItem: {
    opacity: 0.78,
    transform: [{ scale: 0.97 }],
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
