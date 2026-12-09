import { Children, type ReactNode } from 'react';
import { StyleSheet, useWindowDimensions, View, type StyleProp, type ViewStyle } from 'react-native';

import { actionRows } from '@/lib/action-layout';

/** 等宽排布操作按钮，大字体时逐行展示，避免截断操作名称。 */
export function ActionRow({ children, style }: { children: ReactNode; style?: StyleProp<ViewStyle> }) {
  const { width, fontScale } = useWindowDimensions();
  const rows = actionRows(Children.toArray(children), width, fontScale);

  return (
    <View style={[styles.group, style]}>
      {rows.map((row, rowIndex) => (
        <View key={rowIndex} style={styles.row}>
          {row.map((child, index) => (
            <View key={index} style={styles.cell}>{child}</View>
          ))}
        </View>
      ))}
    </View>
  );
}

const styles = StyleSheet.create({
  group: { gap: 8, alignSelf: 'stretch' },
  row: { flexDirection: 'row', alignItems: 'stretch', gap: 8 },
  cell: { flex: 1, minWidth: 0 },
});
