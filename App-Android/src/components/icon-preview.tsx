import { Image } from 'expo-image';
import { useState } from 'react';
import { StyleSheet, View } from 'react-native';

import { ThemedText } from '@/components/themed-text';
import { useTheme } from '@/hooks/use-theme';
import { apiBaseUrl } from '@/lib/api-client';
import { resolveImageUrl } from '@/lib/image-preview-source';

/**
 * 技能与社交图标预览
 * 支持外部图片地址和站内公开展示图。
 */
export function IconPreview({ value, compact = false, showValue = false }: {
  value?: string | null;
  compact?: boolean;
  showValue?: boolean;
}) {
  const colors = useTheme();
  const [failedSource, setFailedSource] = useState('');
  const icon = value?.trim() ?? '';
  const source = resolveImageUrl(icon, icon.startsWith('/api/v1/blog/display-images/') ? apiBaseUrl : '');

  if (!source) {
    return showValue || (compact && icon)
      ? <ThemedText type="small" selectable={showValue}>{icon || '—'}</ThemedText>
      : null;
  }

  const size = compact ? 32 : 64;
  return (
    <View style={styles.preview}>
      {failedSource === source ? (
        <ThemedText type="caption" themeColor="textMuted">图片加载失败</ThemedText>
      ) : (
        <Image
          key={source}
          source={source}
          contentFit="contain"
          accessibilityLabel="图标预览"
          accessible={!compact}
          onError={() => setFailedSource(source)}
          style={[styles.image, { width: size, height: size, backgroundColor: colors.backgroundElement }]}
        />
      )}
      {showValue && <ThemedText type="small" selectable>{icon}</ThemedText>}
    </View>
  );
}

const styles = StyleSheet.create({
  preview: { alignSelf: 'flex-start', maxWidth: '100%', gap: 6 },
  image: { borderRadius: 8 },
});
