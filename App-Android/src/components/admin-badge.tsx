import { StyleSheet, View } from 'react-native';

import { ThemedText } from '@/components/themed-text';
import { badgeColors } from '@/constants/badge-colors';
import { Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';

const tones = {
  ...badgeColors,
  success: badgeColors.green,
  pending: badgeColors.amber,
  private: badgeColors.violet,
  danger: badgeColors.red,
};

export type BadgeTone = keyof typeof tones | 'neutral' | 'solid';

/**
 * 状态标签
 * 按当前主题选取文字和背景色，可附加状态圆点。
 */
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
  let foreground: string = colors.textSecondary;
  let background: string = colors.backgroundElement;
  let border: string = colors.hairline;
  if (tone === 'solid') {
    foreground = colors.actionText;
    background = colors.action;
    border = colors.action;
  } else if (tone !== 'neutral') {
    const [lightText, lightBackground, darkText, darkBackground] = tones[tone];
    foreground = colors.isDark ? darkText : lightText;
    background = colors.isDark ? darkBackground : lightBackground;
    border = tone.startsWith('strong-') ? background : `${foreground}4d`;
  }

  return (
    <View
      accessible
      accessibilityLabel={label}
      style={[
        styles.badge,
        {
          backgroundColor: background,
          borderColor: border,
          borderRadius: pill ? Radii.pill : Radii.tag,
        },
      ]}>
      {dot && <View style={[styles.dot, { backgroundColor: foreground }]} />}
      <ThemedText
        style={[styles.label, { color: foreground }]}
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
