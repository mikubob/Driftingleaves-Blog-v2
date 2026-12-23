import type { ReactNode } from 'react';
import { StyleSheet, View } from 'react-native';

import { ThemedText } from '@/components/themed-text';
import { Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';

/**
 * 详情卡片
 * 将相关字段放在同一卡片中，相邻字段用细线分隔。
 */
export function DetailCard({ children }: { children: ReactNode }) {
  const colors = useTheme();
  return (
    <View style={[styles.card, { backgroundColor: colors.hairline, borderColor: colors.hairline }]}>
      {children}
    </View>
  );
}

/** 显示一个详情字段，支持文本或状态徽标。 */
export function DetailRow({ label, value, mono = false, children }: {
  label: string;
  value?: string | number;
  mono?: boolean;
  children?: ReactNode;
}) {
  const colors = useTheme();
  return (
    <View style={[styles.row, { backgroundColor: colors.surface }]}>
      <ThemedText type="caption" themeColor="textMuted" style={styles.label}>
        {label}
      </ThemedText>
      {children ?? (
        <ThemedText type={mono ? 'code' : 'small'} style={styles.value} selectable>
          {value}
        </ThemedText>
      )}
    </View>
  );
}

const styles = StyleSheet.create({
  card: {
    borderRadius: Radii.card,
    borderWidth: 1,
    overflow: 'hidden',
    gap: StyleSheet.hairlineWidth,
  },
  row: {
    paddingHorizontal: 14,
    paddingVertical: 11,
    gap: 4,
  },
  label: {
    fontWeight: '600',
  },
  value: {
    fontSize: 14.5,
    lineHeight: 20,
  },
});
