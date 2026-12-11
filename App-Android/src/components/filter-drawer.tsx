import { useState, type ReactNode } from 'react';
import { StyleSheet, TextInput, View } from 'react-native';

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

/** 展开并搜索较长的单选列表，收起时保留当前条件。 */
export function SearchableFilterOptions({
  label, options, value, onChange, customCode, emptyLabel = '全部', disabled = false,
}: {
  label: string;
  options: readonly FilterOption<string>[];
  value: string;
  onChange: (value: string) => void;
  customCode?: RegExp;
  emptyLabel?: string;
  disabled?: boolean;
}) {
  const colors = useTheme();
  const [expanded, setExpanded] = useState(false);
  const [search, setSearch] = useState('');
  const keyword = search.trim().toLowerCase();
  const selected = options.find((option) => option.value === value);
  const matches = expanded ? options.filter((option) =>
    option.label.toLowerCase().includes(keyword) || option.value.toLowerCase().includes(keyword),
  ) : [];
  const visible = [{ label: emptyLabel, value: '' }, ...matches];
  if (value && !matches.some((option) => option.value === value)) {
    visible.splice(1, 0, selected ?? { label: value, value });
  }
  if (expanded && customCode?.test(search.trim()) && !visible.some((option) => option.value === search.trim())) {
    visible.push({ label: `使用代码 ${search.trim()}`, value: search.trim() });
  }
  if (disabled) {
    return <ThemedText type="small">{label}  {selected?.label ?? (value || emptyLabel)}</ThemedText>;
  }

  return (
    <FilterOptionGroup label={label} options={visible} value={value} onChange={(next) => {
      onChange(next);
      setExpanded(false);
      setSearch('');
    }}>
      <PressableScale style={styles.expand} accessibilityRole="button"
        accessibilityState={{ expanded }} onPress={() => setExpanded(!expanded)}>
        <ThemedText type="smallBold" themeColor="info">{expanded ? `收起${label}` : `选择${label}`}</ThemedText>
      </PressableScale>
      {expanded && (
        <TextInput accessibilityLabel={`搜索${label}`} placeholder={`搜索${label}`}
          placeholderTextColor={colors.textSecondary} value={search} onChangeText={setSearch}
          autoCapitalize="none" autoCorrect={false}
          style={[styles.search, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.surface }]} />
      )}
    </FilterOptionGroup>
  );
}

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
                  borderColor: active ? colors.info : colors.controlBorder,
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
  expand: { alignSelf: 'flex-start', minHeight: 48, paddingHorizontal: 8, justifyContent: 'center' },
  search: { minHeight: 48, paddingHorizontal: 12, borderWidth: 1, borderRadius: Radii.control },
});
