import { StyleSheet, View } from 'react-native';

import { ThemedText } from '@/components/themed-text';
import { Radii, type ThemeColor } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';

const tones: Record<
  'neutral' | 'success' | 'pending' | 'private' | 'danger' | 'info' | 'solid' | 'author' | 'siteAuthor',
  readonly [ThemeColor, ThemeColor, ThemeColor]
> = {
  neutral: ['textSecondary', 'backgroundElement', 'hairline'],
  success: ['success', 'successSoft', 'successBorder'],
  pending: ['comment', 'commentSoft', 'commentBorder'],
  private: ['privateText', 'privateSoft', 'privateBorder'],
  danger: ['danger', 'dangerSoft', 'dangerBorder'],
  info: ['info', 'infoSoft', 'hairline'],
  solid: ['actionText', 'action', 'action'],
  author: ['author', 'authorSoft', 'authorBorder'],
  siteAuthor: ['message', 'messageSoft', 'hairline'],
};

export type BadgeTone = keyof typeof tones;

/** 状态标签：沿用 Web 管理端 .status-tag 细描边与圆点样式。 */
export function AdminBadge({
  label,
  tone = 'neutral',
  dot = false,
  pill = false,
}: {
  label: string;
  tone?: BadgeTone;
  dot?: boolean;
  pill?: boolean;
}) {
  const colors = useTheme();
  const [foreground, background, border] = tones[tone];

  return (
    <View
      accessible
      accessibilityLabel={label}
      style={[
        styles.badge,
        {
          backgroundColor: colors[background],
          borderColor: colors[border],
          borderRadius: pill ? Radii.pill : Radii.tag,
        },
      ]}>
      {dot && <View style={[styles.dot, { backgroundColor: colors[foreground] }]} />}
      <ThemedText
        style={[styles.label, { color: colors[foreground] }]}
        numberOfLines={1}>
        {label}
      </ThemedText>
    </View>
  );
}

const styles = StyleSheet.create({
  badge: {
    alignSelf: 'flex-start',
    maxWidth: '100%',
    flexDirection: 'row',
    alignItems: 'center',
    gap: 5,
    paddingHorizontal: 8,
    paddingVertical: 3,
    borderWidth: 1,
  },
  dot: {
    width: 5,
    height: 5,
    borderRadius: 99,
    flexShrink: 0,
  },
  label: {
    fontSize: 11.5,
    lineHeight: 16,
    fontWeight: '600',
    flexShrink: 1,
  },
});
