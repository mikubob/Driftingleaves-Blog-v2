import { ActivityIndicator, StyleSheet, View } from 'react-native';

import { ThemedText } from '@/components/themed-text';
import { useTheme } from '@/hooks/use-theme';
import type { UploadProgress } from '@/hooks/use-upload-progress';

/** 显示已发送的百分比，发送完成后等待服务端确认。 */
export function FileUploadProgress({ progress, onDark = false }: { progress: UploadProgress | null; onDark?: boolean }) {
  const colors = useTheme();
  if (!progress) return null;

  const { label, percentage } = progress;
  const status = percentage === 100 ? '等待服务器确认' : '上传中';
  const textColor = onDark ? '#ffffff' : colors.textSecondary;
  const fillColor = onDark ? colors.textOnPrimary : colors.action;
  const trackColor = onDark ? '#292929' : colors.backgroundElement;
  return (
    <View
      accessible
      accessibilityRole="progressbar"
      accessibilityLabel={`${label}，${status}`}
      accessibilityValue={percentage === null ? undefined : { min: 0, max: 100, now: percentage }}
      style={styles.container}>
      <View style={styles.row}>
        <ThemedText type="caption" style={[styles.label, { color: textColor }]}>
          {label} · {status}
        </ThemedText>
        {percentage === null ? (
          <ActivityIndicator size="small" color={fillColor} />
        ) : (
          <ThemedText type="caption" style={{ color: textColor }}>{percentage}%</ThemedText>
        )}
      </View>
      <View style={[styles.track, { backgroundColor: trackColor }]}>
        {percentage !== null && (
          <View style={[styles.fill, { width: `${percentage}%`, backgroundColor: fillColor }]} />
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
