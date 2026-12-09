import type { ReactNode } from 'react';
import { StyleSheet, View } from 'react-native';

import { BottomSheet } from '@/components/bottom-sheet';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ThemedText } from '@/components/themed-text';
import { Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';

type FilterDrawerProps = {
  title?: string;
  close: () => void;
  onReset: () => void;
  onApply: () => void;
  error?: string;
  compact?: boolean;
  children: ReactNode;
};

/** 可复用的管理列表筛选抽屉：统一提供条件区、重置（回第一页）与应用筛选按钮。 */
export function FilterDrawer({
  title = '筛选条件',
  close,
  onReset,
  onApply,
  error,
  compact = false,
  children,
}: FilterDrawerProps) {
  return (
    <BottomSheet title={title} close={close} compact={compact} footer={
      <View style={styles.footer}>
        {!!error && <ThemedText type="small" themeColor="danger" accessibilityLiveRegion="polite">{error}</ThemedText>}
        <View style={styles.actions}>
          <ActionButton label="重置" variant="secondary" onPress={onReset} style={styles.button} />
          <ActionButton label="应用筛选" onPress={onApply} style={styles.button} />
        </View>
      </View>
    }>
      <View style={styles.body}>{children}</View>
    </BottomSheet>
  );
}

export type FilterOption<T> = {
  label: string;
  value: T;
};

type FilterOptionGroupProps<T> = {
  label: string;
  options: readonly FilterOption<T>[];
  value: T;
  onChange: (value: T) => void;
  children?: ReactNode;
};

/** 筛选抽屉内的单选胶囊组。 */
export function FilterOptionGroup<T>({
  label,
  options,
  value,
  onChange,
  children,
}: FilterOptionGroupProps<T>) {
  const colors = useTheme();
  return (
    <View style={styles.group}>
      <ThemedText type="smallBold" themeColor="textSecondary">
        {label}
      </ThemedText>
      {children}
      <View style={styles.pillRow}>
        {options.map((option) => {
          const active = option.value === value;
          return (
            <PressableScale
              key={String(option.value)}
              accessibilityRole="button"
              accessibilityLabel={option.label}
              accessibilityState={{ selected: active }}
              pressedScale={0.96}
              onPress={() => onChange(option.value)}
              style={[
                styles.pill,
                {
                  backgroundColor: active ? colors.infoSoft : colors.surface,
                  borderColor: active ? colors.info : colors.border,
                },
              ]}>
              <ThemedText
                style={[styles.pillText, { color: active ? colors.info : colors.textSecondary }]}>
                {option.label}
              </ThemedText>
            </PressableScale>
          );
        })}
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  footer: { gap: 8 },
  body: {
    gap: 16,
  },
  group: {
    gap: 10,
  },
  pillRow: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    gap: 8,
  },
  pill: {
    minHeight: 48,
    paddingHorizontal: 16,
    borderRadius: Radii.pill,
    borderWidth: 1,
    alignItems: 'center',
    justifyContent: 'center',
  },
  pillText: {
    fontSize: 13.5,
    fontWeight: '600',
  },
  actions: {
    flexDirection: 'row',
    gap: 10,
  },
  button: {
    flex: 1,
  },
});
