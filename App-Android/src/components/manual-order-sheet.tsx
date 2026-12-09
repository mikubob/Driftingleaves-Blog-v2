import { SymbolView } from 'expo-symbols';
import { useEffect, useEffectEvent, useRef, useState } from 'react';
import { ActivityIndicator, StyleSheet, View } from 'react-native';

import { BottomSheet } from '@/components/bottom-sheet';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ResourceEmptyCard, ResourceErrorCard } from '@/components/resource-state-view';
import { ThemedText } from '@/components/themed-text';
import { Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { isSessionEnded, SessionError, sessionErrorText } from '@/lib/api-client';

export type ManualOrderItem = {
  id: string;
  label: string;
  sortOrder: number;
};

type ManualOrderSheetProps = {
  title?: string;
  generation: string;
  loadOrder: (generation: string) => Promise<{ items: ManualOrderItem[]; revision: string }>;
  saveOrder: (generation: string, ids: string[], revision: string) => Promise<void>;
  onSessionEnded: () => void;
  onSaved: () => void;
  close: () => void;
};

/**
 * 可复用的手动排序抽屉（适配七类可排序资源）：
 * GET 读取完整顺序与 X-Revision，调整后 PUT 提交完整 ids 与 If-Revision；
 * 收到 412 时提示顺序已变并提供重新加载入口。
 */
export function ManualOrderSheet({
  title = '调整排序',
  generation,
  loadOrder,
  saveOrder,
  onSessionEnded,
  onSaved,
  close,
}: ManualOrderSheetProps) {
  const colors = useTheme();
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const [conflict, setConflict] = useState(false);
  const [revision, setRevision] = useState('');
  const [original, setOriginal] = useState<ManualOrderItem[]>([]);
  const [items, setItems] = useState<ManualOrderItem[]>([]);
  const requestId = useRef(0);

  async function load() {
    const attempt = ++requestId.current;
    setLoading(true);
    setError('');
    setConflict(false);
    setRevision('');
    try {
      const result = await loadOrder(generation);
      if (attempt !== requestId.current) return;
      if (result.items.length > 0 && !result.revision) {
        setError('未获取到排序版本信息，请重试');
        return;
      }
      setRevision(result.revision);
      setOriginal(result.items);
      setItems(result.items);
    } catch (failure) {
      if (attempt !== requestId.current) return;
      if (isSessionEnded(failure)) {
        onSessionEnded();
        close();
      } else {
        setError(sessionErrorText(failure, '排序列表加载失败'));
      }
    } finally {
      if (attempt === requestId.current) {
        setLoading(false);
      }
    }
  }

  const loadOnOpen = useEffectEvent(load);
  useEffect(() => {
    const timer = setTimeout(() => void loadOnOpen(), 0);
    return () => {
      clearTimeout(timer);
      requestId.current += 1;
    };
  }, [generation, loadOrder]);

  const dirty =
    items.length === original.length &&
    items.some((item, index) => item.id !== original[index]?.id);

  function moveItem(fromIndex: number, toIndex: number) {
    if (saving || conflict || fromIndex === toIndex || toIndex < 0 || toIndex >= items.length) return;
    setItems((current) => {
      const next = [...current];
      const [moved] = next.splice(fromIndex, 1);
      next.splice(toIndex, 0, moved);
      return next;
    });
  }

  async function handleSave() {
    if (saving || conflict || !dirty || !revision) return;
    const attempt = ++requestId.current;
    setSaving(true);
    setError('');
    setConflict(false);
    try {
      await saveOrder(
        generation,
        items.map((item) => item.id),
        revision,
      );
      if (attempt !== requestId.current) return;
      onSaved();
      close();
    } catch (failure) {
      if (attempt !== requestId.current) return;
      if (isSessionEnded(failure)) {
        onSessionEnded();
        close();
        return;
      }
      if (failure instanceof SessionError && (failure.status === 412 || failure.code === 'REVISION_CONFLICT')) {
        setConflict(true);
        setError('列表顺序已变化，请重新加载后再调整排序');
      } else {
        setError(sessionErrorText(failure, '保存排序失败'));
      }
    } finally {
      if (attempt === requestId.current) {
        setSaving(false);
      }
    }
  }

  return (
    <BottomSheet
      title={title}
      dismissDisabled={saving}
      close={close}
      footer={!loading && revision && items.length > 0 ? (
        <View style={styles.footer}>
          {!!error && <ThemedText type="small" themeColor="danger" accessibilityLiveRegion="polite">{error}</ThemedText>}
          <View style={styles.footerActions}>
            <ActionButton label="取消" variant="secondary" disabled={saving} onPress={close} style={styles.footerButton} />
            {conflict ? (
              <ActionButton label="重新加载顺序" onPress={() => void load()} style={styles.footerButton} />
            ) : (
              <ActionButton
                label={saving ? '正在保存…' : error ? '重试保存' : '保存排序'}
                loading={saving}
                disabled={!dirty}
                onPress={() => void handleSave()}
                style={styles.footerButton}
              />
            )}
          </View>
        </View>
      ) : undefined}>
      {loading && (
        <View style={styles.loadingWrap}>
          <ActivityIndicator size="small" color={colors.text} />
          <ThemedText type="small" themeColor="textSecondary">
            正在加载完整顺序…
          </ThemedText>
        </View>
      )}

      {!loading && error && !revision ? (
        <ResourceErrorCard message={error} onRetry={() => void load()} />
      ) : null}

      {!loading && !error && items.length === 0 && (
        <ResourceEmptyCard icon={{ ios: 'line.3.horizontal', android: 'sort' }} title="暂无可排序记录" />
      )}

      {!loading && revision && items.length > 0 && (
        <View style={styles.list}>
          {items.map((item, index) => (
            <View
              key={item.id}
              style={[
                styles.row,
                { backgroundColor: colors.surface, borderColor: colors.hairline },
              ]}>
              <View style={[styles.rankBadge, { backgroundColor: colors.backgroundElement }]}>
                <ThemedText type="code" style={styles.rankText}>
                  {index + 1}
                </ThemedText>
              </View>
              <ThemedText style={styles.label} numberOfLines={2}>
                {item.label}
              </ThemedText>
              <View style={styles.controls}>
                <PressableScale
                  accessibilityRole="button"
                  accessibilityLabel={`上移 ${item.label}`}
                  disabled={saving || conflict || index === 0}
                  onPress={() => moveItem(index, index - 1)}
                  style={[
                    styles.moveBtn,
                    { backgroundColor: colors.infoSoft },
                  ]}>
                  <SymbolView
                    name={{ ios: 'chevron.up', android: 'keyboard_arrow_up' }}
                    size={18}
                    tintColor={colors.info}
                    accessible={false}
                  />
                </PressableScale>
                <PressableScale
                  accessibilityRole="button"
                  accessibilityLabel={`下移 ${item.label}`}
                  disabled={saving || conflict || index === items.length - 1}
                  onPress={() => moveItem(index, index + 1)}
                  style={[
                    styles.moveBtn,
                    { backgroundColor: colors.infoSoft },
                  ]}>
                  <SymbolView
                    name={{ ios: 'chevron.down', android: 'keyboard_arrow_down' }}
                    size={18}
                    tintColor={colors.info}
                    accessible={false}
                  />
                </PressableScale>
              </View>
            </View>
          ))}
        </View>
      )}
    </BottomSheet>
  );
}

const styles = StyleSheet.create({
  loadingWrap: {
    paddingVertical: 32,
    alignItems: 'center',
    gap: 10,
  },
  list: {
    gap: 8,
  },
  row: {
    minHeight: 56,
    borderRadius: Radii.card,
    borderWidth: 1,
    paddingHorizontal: 12,
    paddingVertical: 8,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
  },
  rankBadge: {
    minWidth: 28,
    height: 28,
    borderRadius: 8,
    paddingHorizontal: 6,
    alignItems: 'center',
    justifyContent: 'center',
  },
  rankText: {
    fontSize: 12.5,
    fontWeight: '700',
  },
  label: {
    flex: 1,
    fontSize: 15,
    fontWeight: '500',
  },
  controls: {
    flexDirection: 'row',
    gap: 6,
  },
  moveBtn: {
    width: 48,
    height: 48,
    borderRadius: 10,
    alignItems: 'center',
    justifyContent: 'center',
  },
  footer: {
    gap: 8,
  },
  footerActions: {
    flexDirection: 'row',
    gap: 10,
  },
  footerButton: {
    flex: 1,
  },
});
