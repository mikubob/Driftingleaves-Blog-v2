import { DateTimePicker } from '@expo/ui/community/datetime-picker';
import { useState } from 'react';
import { Keyboard, StyleSheet, TextInput, useColorScheme, View } from 'react-native';

import { ActionButton } from '@/components/pressable-scale';
import { ThemedText } from '@/components/themed-text';
import { Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { pickerTimeToUtc, type DateTimeRange } from '@/lib/date-time-range';

const timeFields = [
  { key: 'begin', label: '开始时间（含）' },
  { key: 'end', label: '结束时间（不含）' },
] as const;

/** 选择本机日期与时间，按 UTC 保存筛选值。 */
export function DateTimeRangeFields({
  begin, end, onChange, exact = false, onToggleExact,
}: DateTimeRange & {
  onChange: (key: keyof DateTimeRange, value: string) => void;
  exact?: boolean;
  onToggleExact?: () => void;
}) {
  const colors = useTheme();
  const scheme = useColorScheme();
  const [picker, setPicker] = useState<{ field: keyof DateTimeRange; mode: 'date' | 'time'; value: Date } | null>(null);
  const values = { begin, end };

  return (
    <View style={styles.group}>
      <ThemedText type="caption" themeColor="textSecondary">{exact ? 'UTC 时间' : '本机时间'}</ThemedText>
      {timeFields.map(({ key, label }) => {
        const value = values[key];
        const date = new Date(value);
        const valid = !Number.isNaN(date.getTime());
        const display = valid ? date.toLocaleString('zh-CN', { hour12: false }) : value;
        return (
          <View key={key} style={styles.field}>
            <ThemedText type="smallBold" themeColor="textSecondary">{label}</ThemedText>
            <View style={styles.row}>
              {exact ? (
                <TextInput accessibilityLabel={label} value={value} onChangeText={(text) => onChange(key, text)}
                  autoCapitalize="none" autoCorrect={false}
                  placeholder="2026-12-01T00:00:00.000Z" placeholderTextColor={colors.textSecondary}
                  style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.surface }]} />
              ) : (
                <ActionButton label={display || '选择日期和时间'}
                  accessibilityLabel={display ? `${label}，${display}` : `选择${label}`}
                  variant="secondary" style={styles.fill} onPress={() => {
                    Keyboard.dismiss();
                    setPicker({ field: key, mode: 'date', value: valid ? date : new Date() });
                  }} />
              )}
              {!!value && <ActionButton label="清除" accessibilityLabel={`清除${label}`} variant="ghost"
                onPress={() => onChange(key, '')} />}
            </View>
          </View>
        );
      })}
      {onToggleExact && (
        <ActionButton label={exact ? '使用日期和时间选择器' : '输入精确 UTC 时间'} variant="ghost" onPress={onToggleExact} />
      )}
      {picker && (
        <DateTimePicker key={picker.mode} mode={picker.mode} value={picker.value} is24Hour
          accentColor={colors.info} themeVariant={scheme === 'dark' ? 'dark' : 'light'}
          positiveButton={{ label: picker.mode === 'date' ? '下一步' : '确定' }}
          negativeButton={{ label: '取消' }} onDismiss={() => setPicker(null)}
          onValueChange={(_, selected) => {
            if (picker.mode === 'date') {
              setPicker({ ...picker, mode: 'time', value: selected });
              return;
            }
            onChange(picker.field, pickerTimeToUtc(selected));
            setPicker(null);
          }} />
      )}
    </View>
  );
}

const styles = StyleSheet.create({
  group: { gap: 12 },
  field: { gap: 6 },
  row: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  fill: { flex: 1 },
  input: { flex: 1, minHeight: 48, paddingHorizontal: 12, borderWidth: 1, borderRadius: Radii.control },
});
