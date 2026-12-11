import { SymbolView, type AndroidSymbol, type SFSymbol } from 'expo-symbols';
import { Platform, StyleSheet, useWindowDimensions, View, type ViewStyle } from 'react-native';

import { ActionRow } from '@/components/action-row';
import { PressableScale } from '@/components/pressable-scale';
import { ThemedText } from '@/components/themed-text';
import { Radii, type ThemePalette } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';

const actionIcons: Record<string, { ios: SFSymbol; android: AndroidSymbol }> = {
  approve: { ios: 'checkmark.circle', android: 'check_circle' },
  reject: { ios: 'xmark.circle', android: 'cancel' },
  delete: { ios: 'trash', android: 'delete' },
  purge: { ios: 'trash.slash', android: 'delete_forever' },
  recycle: { ios: 'trash', android: 'delete' },
  restore: { ios: 'arrow.uturn.backward', android: 'restore' },
  publish: { ios: 'arrow.up.circle', android: 'publish' },
  unpublish: { ios: 'arrow.down.circle', android: 'unpublished' },
  show: { ios: 'eye', android: 'visibility' },
  hide: { ios: 'eye.slash', android: 'visibility_off' },
  enable: { ios: 'checkmark.circle', android: 'check_circle' },
  disable: { ios: 'slash.circle', android: 'block' },
  pending: { ios: 'clock', android: 'schedule' },
  subscribe: { ios: 'bell', android: 'notifications_active' },
  unsubscribe: { ios: 'bell.slash', android: 'notifications_off' },
  block: { ios: 'lock', android: 'lock' },
  unblock: { ios: 'lock.open', android: 'lock_open' },
} as const;

export type SelectionAction = {
  key: string;
  label: string;
  accessibilityLabel?: string;
  variant?: 'primary' | 'secondary' | 'danger' | 'warning' | 'success';
  disabled?: boolean;
  onPress: () => void;
};

type SelectionBarProps = {
  selectedCount: number;
  allVisibleSelected: boolean;
  maxSelection?: number;
  busy?: boolean;
  onToggleSelectAll: () => void;
  onClear?: () => void;
  onExit: () => void;
  actions: readonly SelectionAction[];
};

/** 统一卡片选中态，使用不透明底色和等宽边框。 */
export function selectionCardStyle(colors: ThemePalette, selected: boolean): ViewStyle {
  return {
    backgroundColor: selected ? colors.backgroundSelected : colors.surface,
    borderColor: selected ? colors.selectionBorder : colors.hairline,
    borderWidth: 1,
  };
}

/** 统一多选圆形勾选指示器，跨页面保持一致的尺寸、配色与禁用态表现。 */
export function SelectionCheckbox({ selected, disabled = false }: { selected: boolean; disabled?: boolean }) {
  const colors = useTheme();
  return (
    <View
      style={[
        styles.checkbox,
        {
          backgroundColor: selected ? colors.selectionIndicator : 'transparent',
          borderColor: selected ? colors.selectionIndicator : colors.textMuted,
          opacity: disabled ? (colors.isDark ? 0.65 : 0.4) : 1,
        },
      ]}>
      {selected ? (
        <SymbolView
          name={{ ios: 'checkmark', android: 'check' }}
          size={12}
          tintColor={colors.selectionCheck}
          accessible={false}
        />
      ) : null}
    </View>
  );
}

/** 可复用的批量选择状态栏：展示已选数量、全选本页、退出选择与当前资源支持的批量动作。 */
export function SelectionBar({
  selectedCount,
  allVisibleSelected,
  maxSelection = 100,
  busy = false,
  onToggleSelectAll,
  onClear,
  onExit,
  actions,
}: SelectionBarProps) {
  const colors = useTheme();
  const { fontScale } = useWindowDimensions();
  const symbolBox = Platform.OS === 'ios' ? 20 : Math.ceil(20 * Math.max(1, fontScale));
  const overLimit = selectedCount > maxSelection;
  const actionColors = {
    primary: { text: colors.text, border: colors.controlBorder, background: colors.surface },
    secondary: { text: colors.textSecondary, border: colors.controlBorder, background: colors.surface },
    danger: { text: colors.danger, border: colors.dangerBorder, background: colors.dangerSoft },
    warning: { text: colors.comment, border: colors.commentBorder, background: colors.commentSoft },
    success: { text: colors.success, border: colors.successBorder, background: colors.successSoft },
  };

  return (
    <View style={styles.bar}>
      <View style={styles.topRow}>
        <View style={styles.countWrap} accessibilityLiveRegion="polite">
          <ThemedText type="smallBold" style={styles.countText}>
            已选 {selectedCount} 条
          </ThemedText>
          {overLimit && (
            <ThemedText type="caption" themeColor="danger">
              单次最多操作 {maxSelection} 条，请缩小选择
            </ThemedText>
          )}
        </View>
        <View style={styles.topControls}>
          <PressableScale
            accessibilityRole="button"
            accessibilityLabel={allVisibleSelected ? '取消全选' : '全选已加载'}
            disabled={busy}
            onPress={onToggleSelectAll}
            style={[styles.textButton, { backgroundColor: colors.surface, borderColor: colors.controlBorder }]}>
            <ThemedText type="small" themeColor="info" style={styles.textButtonLabel}>
              {allVisibleSelected ? '取消全选' : '全选'}
            </ThemedText>
          </PressableScale>
          {onClear && selectedCount > 0 && !allVisibleSelected && (
            <PressableScale
              accessibilityRole="button"
              accessibilityLabel="取消选择"
              disabled={busy}
              onPress={onClear}
              style={[styles.textButton, { backgroundColor: colors.surface, borderColor: colors.controlBorder }]}>
              <ThemedText type="small" themeColor="textSecondary" style={styles.textButtonLabel}>
                取消选择
              </ThemedText>
            </PressableScale>
          )}
          <PressableScale
            accessibilityRole="button"
            accessibilityLabel="退出选择"
            disabled={busy}
            onPress={onExit}
            style={[styles.textButton, { backgroundColor: colors.surface, borderColor: colors.controlBorder }]}>
            <ThemedText type="small" themeColor="text" style={styles.textButtonLabel}>
              完成
            </ThemedText>
          </PressableScale>
        </View>
      </View>

      {actions.length > 0 && (
        <ActionRow>
          {actions.map((action) => (
            <PressableScale
              key={action.key}
              accessibilityRole="button"
              accessibilityLabel={action.accessibilityLabel ?? action.label}
              accessibilityState={{ disabled: busy || selectedCount === 0 || overLimit || action.disabled }}
              disabled={busy || selectedCount === 0 || overLimit || action.disabled}
              dimWhenDisabled={false}
              onPress={action.onPress}
              style={[
                styles.actionButton,
                {
                  backgroundColor: actionColors[action.variant ?? 'primary'].background,
                  borderColor: actionColors[action.variant ?? 'primary'].border,
                  opacity: busy || selectedCount === 0 || overLimit || action.disabled ? 0.65 : 1,
                },
              ]}>
              <SymbolView
                name={{ ...actionIcons[action.key], web: actionIcons[action.key].android }}
                size={20}
                style={{ width: symbolBox, height: symbolBox, flexShrink: 0 }}
                tintColor={actionColors[action.variant ?? 'primary'].text}
                accessible={false}
              />
              <ThemedText type="smallBold" style={[styles.actionLabel, { color: actionColors[action.variant ?? 'primary'].text }]}>
                {action.label}
              </ThemedText>
            </PressableScale>
          ))}
        </ActionRow>
      )}
    </View>
  );
}

const styles = StyleSheet.create({
  bar: {
    gap: 12,
  },
  topRow: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 8,
  },
  countWrap: {
    flex: 1,
    minWidth: 100,
    gap: 4,
  },
  countText: {
    fontSize: 14,
    fontVariant: ['tabular-nums'],
  },
  topControls: {
    marginLeft: 'auto',
    flexDirection: 'row',
    flexWrap: 'wrap',
    alignItems: 'center',
    gap: 8,
  },
  textButton: {
    minHeight: 48,
    minWidth: 48,
    paddingHorizontal: 12,
    alignItems: 'center',
    paddingVertical: 8,
    justifyContent: 'center',
    borderWidth: 1,
    borderRadius: Radii.control,
  },
  textButtonLabel: {
    lineHeight: 20,
    includeFontPadding: false,
    textAlign: 'center',
    fontWeight: '600',
  },
  actionButton: {
    flexGrow: 1,
    maxWidth: '100%',
    minHeight: 48,
    minWidth: 48,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 4,
    paddingHorizontal: 6,
    paddingVertical: 8,
    borderRadius: Radii.control,
    borderWidth: 1,
  },
  actionLabel: {
    fontSize: 13,
    lineHeight: 20,
    includeFontPadding: false,
    textAlign: 'center',
    flexShrink: 1,
  },
  checkbox: {
    width: 20,
    height: 20,
    borderRadius: 10,
    borderWidth: 1.5,
    alignItems: 'center',
    justifyContent: 'center',
    flexShrink: 0,
  },
});
