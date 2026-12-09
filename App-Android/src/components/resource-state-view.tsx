import { SymbolView, type SymbolViewProps } from 'expo-symbols';
import { StyleSheet, useColorScheme, View } from 'react-native';

import { ActionButton } from '@/components/pressable-scale';
import { SkeletonBox } from '@/components/skeleton';
import { ThemedText } from '@/components/themed-text';
import { cardShadow, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';

type LoadingSkeletonProps = {
  label?: string;
  count?: number;
};

/** 列表首次加载骨架屏。 */
export function ResourceListSkeleton({ label = '正在加载', count = 3 }: LoadingSkeletonProps) {
  const colors = useTheme();
  const isDark = useColorScheme() === 'dark';

  return (
    <View accessible accessibilityState={{ busy: true }} style={styles.stack} accessibilityLabel={label}>
      {Array.from({ length: count }).map((_, index) => (
        <View
          key={index}
          style={[
            styles.skeletonCard,
            { backgroundColor: colors.surface, borderColor: colors.hairline },
            cardShadow(isDark),
          ]}>
          <View style={styles.skeletonTop}>
            <SkeletonBox width="52%" height={18} radius={6} />
            <SkeletonBox width={54} height={22} radius={7} />
          </View>
          <SkeletonBox width="38%" height={12} radius={5} />
          <SkeletonBox width="78%" height={12} radius={5} />
        </View>
      ))}
    </View>
  );
}

type ErrorCardProps = {
  message: string;
  onRetry: () => void;
  retryLabel?: string;
};

/** 保留失败请求的页码与刷新方式，重试时继续原来的加载操作。 */
export type ResourcePageError = {
  message: string;
  page: number;
  pullRefresh: boolean;
};

/** 列表加载失败或翻页失败提示卡片，保留重试入口。 */
export function ResourceErrorCard({ message, onRetry, retryLabel = '重试' }: ErrorCardProps) {
  const colors = useTheme();
  return (
    <View
      accessibilityRole="alert"
      style={[styles.errorCard, { backgroundColor: colors.dangerSoft, borderColor: colors.dangerBorder }]}>
      <ThemedText type="small" themeColor="danger">
        {message}
      </ThemedText>
      <ActionButton label={retryLabel} variant="secondary" onPress={onRetry} />
    </View>
  );
}

type EmptyCardProps = {
  icon: SymbolViewProps['name'];
  title: string;
  actionLabel?: string;
  onAction?: () => void;
};

/** 列表成功加载零条时的空态卡片。 */
export function ResourceEmptyCard({ icon, title, actionLabel, onAction }: EmptyCardProps) {
  const colors = useTheme();
  return (
    <View style={[styles.emptyCard, { backgroundColor: colors.surface, borderColor: colors.hairline }]}>
      <View style={[styles.emptyIcon, { backgroundColor: colors.backgroundElement }]}>
        <SymbolView name={icon} size={22} tintColor={colors.textMuted} accessible={false} />
      </View>
      <ThemedText type="small" themeColor="textSecondary">
        {title}
      </ThemedText>
      {actionLabel && onAction && (
        <ActionButton label={actionLabel} variant="secondary" onPress={onAction} style={styles.emptyAction} />
      )}
    </View>
  );
}

const styles = StyleSheet.create({
  stack: {
    gap: 10,
  },
  skeletonCard: {
    borderRadius: Radii.card,
    borderWidth: 1,
    padding: 15,
    gap: 10,
  },
  skeletonTop: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 8,
  },
  errorCard: {
    borderRadius: Radii.card,
    borderWidth: 1,
    padding: 15,
    gap: 12,
  },
  emptyCard: {
    borderRadius: Radii.card,
    borderWidth: 1,
    paddingVertical: 32,
    paddingHorizontal: 20,
    alignItems: 'center',
    gap: 10,
  },
  emptyIcon: {
    width: 44,
    height: 44,
    borderRadius: 22,
    alignItems: 'center',
    justifyContent: 'center',
  },
  emptyAction: {
    marginTop: 4,
    minWidth: 120,
  },
});
