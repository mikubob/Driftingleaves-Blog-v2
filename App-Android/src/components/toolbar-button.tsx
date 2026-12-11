import { SymbolView } from 'expo-symbols';
import { ActivityIndicator, Platform, StyleSheet, useWindowDimensions } from 'react-native';

import { PressableScale } from '@/components/pressable-scale';
import { ThemedText } from '@/components/themed-text';
import { Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';

const icons = {
  filter: { ios: 'line.3.horizontal.decrease', android: 'filter_list' },
  select: { ios: 'checklist', android: 'checklist' },
  close: { ios: 'xmark', android: 'close' },
  sort: { ios: 'arrow.up.arrow.down', android: 'swap_vert' },
  refresh: { ios: 'arrow.clockwise', android: 'refresh' },
  more: { ios: 'ellipsis', android: 'more_horiz' },
  photo: { ios: 'photo', android: 'photo_camera' },
  info: { ios: 'info.circle', android: 'info' },
  download: { ios: 'arrow.down.circle', android: 'download' },
  image: { ios: 'photo.on.rectangle', android: 'image' },
} as const;

/** 非通用图标默认附带简短文字，确保用户一眼理解按钮用途。 */
const defaultShortLabels: Partial<Record<keyof typeof icons, string>> = {
  select: '多选',
  sort: '排序',
};

/** 显示工具栏按钮，统一 4px 间距刻度与 20px 图标规格，非直觉图标附带简短文字。 */
export function ToolbarButton({
  icon, label, text, iconOnly = false, onPress, count = 0, active, disabled = false, loading = false,
}: {
  icon: keyof typeof icons;
  label: string;
  /** 可选按钮可见简短文案；未传时对 select/sort 等非通用图标自动展示默认短文案。 */
  text?: string;
  /** 强制仅展示纯图标。 */
  iconOnly?: boolean;
  onPress: () => void;
  count?: number;
  active?: boolean;
  disabled?: boolean;
  loading?: boolean;
}) {
  const colors = useTheme();
  const { fontScale } = useWindowDimensions();
  const highlighted = active || count > 0;
  const unavailable = disabled || loading;
  const tint = highlighted ? colors.info : colors.textSecondary;
  const symbol = icons[icon];
  const visibleText = iconOnly ? undefined : (text ?? defaultShortLabels[icon]);
  // Android 与网页用字体渲染图标，给大字号预留相应尺寸。
  const symbolBox = Platform.OS === 'ios' ? 20 : Math.ceil(20 * Math.max(1, fontScale));

  return (
    <PressableScale
      accessibilityRole="button"
      accessibilityLabel={count > 0 ? `${label}，已应用 ${count} 项` : label}
      accessibilityState={{
        disabled: unavailable,
        busy: loading,
        selected: count > 0 || active,
      }}
      hitSlop={4}
      disabled={unavailable}
      onPress={onPress}
      style={[
        styles.button,
        visibleText ? styles.buttonWithText : null,
        {
          backgroundColor: highlighted ? colors.backgroundSelected : colors.surface,
          borderColor: highlighted ? colors.selectionBorder : colors.controlBorder,
        },
      ]}>
      {loading ? (
        <ActivityIndicator size="small" color={tint} />
      ) : (
        <SymbolView
          name={{ ...symbol, web: symbol.android }}
          size={20}
          tintColor={tint}
          accessible={false}
          style={{ width: symbolBox, height: symbolBox }}
        />
      )}
      {visibleText ? (
        <ThemedText type="caption" numberOfLines={1} style={[styles.textLabel, { color: tint }]}>
          {visibleText}
        </ThemedText>
      ) : null}
      {count > 0 && <ThemedText type="caption" style={[styles.countLabel, { color: tint }]}>{count}</ThemedText>}
    </PressableScale>
  );
}

const styles = StyleSheet.create({
  button: {
    minHeight: 48,
    minWidth: 48,
    borderRadius: Radii.control,
    borderWidth: 1,
    paddingHorizontal: 12,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 8,
  },
  buttonWithText: {
    paddingHorizontal: 12,
  },
  textLabel: {
    fontSize: 13,
    lineHeight: 20,
    includeFontPadding: false,
    fontWeight: '600',
  },
  countLabel: {
    fontVariant: ['tabular-nums'],
    fontWeight: '600',
  },
});
