import { ActivityIndicator, StyleSheet, View } from 'react-native';

import { ThemedText } from '@/components/themed-text';
import { useTheme } from '@/hooks/use-theme';
import type { UploadProgress } from '@/hooks/use-upload-progress';

/** 显示已发送的百分比，发送完成后等待服务端确认。 */
export function FileUploadProgress({ progress }: { progress: UploadProgress | null }) {
  const colors = useTheme();
  if (!progress) return null;

  const { label, percentage } = progress;
  const status = percentage === 100 ? '等待服务器确认' : '上传中';
  return (
    <View
      accessible
      accessibilityRole="progressbar"
      accessibilityLabel={`${label}，${status}`}
      accessibilityValue={percentage === null ? undefined : { min: 0, max: 100, now: percentage }}
      style={styles.container}>
      <View style={styles.row}>
        <ThemedText type="caption" themeColor="textSecondary" style={styles.label}>
          {label} · {status}
        </ThemedText>
        {percentage === null ? (
          <ActivityIndicator size="small" color={colors.action} />
        ) : (
          <ThemedText type="caption" themeColor="textSecondary">{percentage}%</ThemedText>
        )}
      </View>
      <View style={[styles.track, { backgroundColor: colors.backgroundElement }]}>
        {percentage !== null && (
          <View style={[styles.fill, { width: `${percentage}%`, backgroundColor: colors.action }]} />
        )}
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  container: { gap: 5 },
  row: { flexDirection: 'row', alignItems: 'center', gap: 12 },
  label: { flex: 1 },
  track: { height: 6, borderRadius: 99, overflow: 'hidden' },
  fill: { height: '100%', borderRadius: 99 },
});
