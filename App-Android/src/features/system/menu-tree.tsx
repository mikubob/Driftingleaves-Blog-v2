
import { SymbolView } from 'expo-symbols';
import { useState, type ReactNode } from 'react';
import { StyleSheet, View } from 'react-native';

import type { SystemMenu } from '@/api/system';
import { PressableScale } from '@/components/pressable-scale';
import { useTheme } from '@/hooks/use-theme';

/**
 * 系统菜单树
 * 分支节点可展开和收起，同一层级的叶节点与分支对齐。
 */
export function MenuTree({
  nodes, renderRow,
}: {
  nodes: readonly SystemMenu[];
  renderRow: (node: SystemMenu, disclosure: ReactNode) => ReactNode;
}) {
  const colors = useTheme();
  const [collapsed, setCollapsed] = useState<ReadonlySet<string>>(
    () => new Set(nodes.filter((node) => node.children?.length).map((node) => node.menuId)),
  );
  /** 递归渲染当前层级菜单节点及其展开后的子节点。 */
  function render(nodes: readonly SystemMenu[], depth = 0): ReactNode {
    return nodes.map((node) => {
      const expandable = !!node.children?.length;
      const closed = collapsed.has(node.menuId);
      const disclosure = expandable ? (
        <PressableScale
          accessibilityRole="button"
          accessibilityLabel={`${closed ? '展开' : '折叠'}${node.menuName || node.menuCode}`}
          accessibilityState={{ expanded: !closed }}
          onPress={() => setCollapsed((current) => {
            const next = new Set(current);
            if (!next.delete(node.menuId)) next.add(node.menuId);
            return next;
          })}
          style={styles.expand}>
          <SymbolView
            name={closed ? { ios: 'chevron.right', android: 'chevron_right' } : { ios: 'chevron.down', android: 'expand_more' }}
            size={19}
            tintColor={colors.info}
            accessible={false}
          />
        </PressableScale>
      ) : <View style={styles.expand} />;
      return (
        <View key={node.menuId} style={styles.branch}>
          {renderRow(node, disclosure)}
          {!closed && expandable && (
            <View style={[
              styles.branch,
              depth < 3 && styles.nested,
              { borderColor: colors.border },
            ]}>
              {render(node.children ?? [], depth + 1)}
            </View>
          )}
        </View>
      );
    });
  }
  return <View style={styles.branch}>{render(nodes)}</View>;
}

const styles = StyleSheet.create({
  branch: { gap: 8 },
  nested: { marginLeft: 12, paddingLeft: 8, borderLeftWidth: StyleSheet.hairlineWidth },
  expand: { width: 48, height: 48, alignItems: 'center', justifyContent: 'center' },
});
