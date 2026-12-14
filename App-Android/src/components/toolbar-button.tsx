import { SymbolView } from 'expo-symbols';
import { ActivityIndicator, Platform, StyleSheet, useWindowDimensions } from 'react-native';

import { PressableScale } from '@/components/pressable-scale';
import { ThemedText } from '@/components/themed-text';
import { Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';

const icons = {
  add: { ios: 'plus', android: 'add' },
  back: { ios: 'chevron.left', android: 'arrow_back' },
  done: { ios: 'checkmark', android: 'check' },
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

/** 描述一个工具栏操作及其可访问名称和状态。 */
export type ToolbarAction = {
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
};

/** 显示工具栏按钮，顶栏使用 40dp 控件和 48dp 触控区。 */
export function ToolbarButton({
  icon, label, text, iconOnly = false, onPress, count = 0, active, disabled = false, loading = false,
  variant = 'default',
}: ToolbarAction & { variant?: 'default' | 'header' | 'primary' | 'menu' }) {
  const colors = useTheme();
  const { fontScale } = useWindowDimensions();
  const compact = variant === 'header' || variant === 'primary';
  const primary = variant === 'primary';
  const menu = variant === 'menu';
  const back = icon === 'back';
  const highlighted = active || count > 0;
  const unavailable = disabled || loading;
  let tint: string = colors.textSecondary;
  if (primary) tint = colors.actionText;
  else if (highlighted) tint = colors.info;
  else if (back || menu) tint = colors.text;

  const symbol = icons[icon];
  let visibleText = iconOnly ? undefined : text ?? defaultShortLabels[icon];
  if (menu) visibleText = label;
  const symbolSize = primary ? 16 : 20;
  // 固定顶栏限制图标放大，内容区和抽屉按系统字号预留空间。
  const iconScale = compact ? Math.min(1.25, fontScale) : fontScale;
  const symbolBox = Platform.OS === 'ios' ? symbolSize : Math.ceil(symbolSize * Math.max(1, iconScale));
  let backgroundColor: string = colors.surface;
  let borderColor: string = colors.controlBorder;
  if (primary) {
    backgroundColor = colors.action;
    borderColor = colors.action;
  } else if (highlighted) {
    backgroundColor = colors.backgroundSelected;
    borderColor = colors.selectionBorder;
  } else if (back || menu) {
    backgroundColor = 'transparent';
    borderColor = 'transparent';
  }

  return (
    <PressableScale
      accessibilityRole="button"
      accessibilityLabel={count > 0 ? `${label}，已应用 ${count} 项` : label}
      accessibilityState={{
        disabled: unavailable,
        busy: loading,
        selected: count > 0 || active,
      }}
      hitSlop={menu ? undefined : 4}
      disabled={unavailable}
      onPress={onPress}
      style={[
        styles.button,
        compact && styles.compact,
        compact && visibleText && styles.compactWithText,
        compact && !visibleText && !count && styles.compactIcon,
        menu && styles.menuItem,
        { backgroundColor, borderColor },
      ]}>
      {loading ? (
        <ActivityIndicator size="small" color={tint} />
      ) : (
        <SymbolView
          name={{ ...symbol, web: symbol.android }}
          size={symbolSize}
          tintColor={tint}
          accessible={false}
          style={{ width: symbolBox, height: symbolBox }}
        />
      )}
      {visibleText ? (
        <ThemedText
          type="caption"
          numberOfLines={1}
          maxFontSizeMultiplier={compact ? 1.25 : undefined}
          style={[styles.textLabel, menu && styles.menuLabel, { color: tint }]}>
          {visibleText}
        </ThemedText>
      ) : null}
      {count > 0 && (
        <ThemedText
          type="caption"
          maxFontSizeMultiplier={compact ? 1.25 : undefined}
          style={[styles.countLabel, { color: tint }]}>
          {count}
        </ThemedText>
      )}
      {menu && active && count === 0 && (
        <SymbolView name={{ ...icons.done, web: icons.done.android }} size={16} tintColor={tint} accessible={false} />
      )}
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
  compact: {
    height: 40,
    minHeight: 40,
    minWidth: 40,
    paddingHorizontal: 8,
    gap: 4,
  },
  compactWithText: {
    paddingHorizontal: 12,
  },
  compactIcon: {
    width: 40,
    paddingHorizontal: 0,
  },
  menuItem: {
    justifyContent: 'flex-start',
    borderWidth: 0,
    gap: 12,
  },
  menuLabel: {
    flex: 1,
    fontSize: 15,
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
