import { Image } from 'expo-image';
import { StyleSheet, View } from 'react-native';

import { Colors } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';

type BrandMarkProps = {
  size?: number;
  invertInDark?: boolean;
};

/** 漂流叶官方落叶品牌标志，与四端网站 favicon 保持一致。 */
export function BrandMark({ size = 48, invertInDark = true }: BrandMarkProps) {
  const inverted = useTheme().isDark && invertInDark;
  const bg = inverted ? Colors.dark.action : Colors.light.action;
  const stroke = inverted ? Colors.dark.actionText : Colors.light.actionText;
  const radius = Math.round(size * 0.25);
  const svg =
    `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 48 48">` +
    `<rect width="48" height="48" rx="12" fill="${bg}"/>` +
    `<path d="M13 30C10 16 24 11 36 12c1 12-4 26-18 23m-4 1 16-18m-8 9v-8m0 8h8" ` +
    `fill="none" stroke="${stroke}" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"/>` +
    `</svg>`;
  const uri = `data:image/svg+xml;utf8,${encodeURIComponent(svg)}`;

  return (
    <View accessible={false} style={[styles.box, { width: size, height: size, borderRadius: radius }]}>
      <Image source={{ uri }} style={{ width: size, height: size }} contentFit="contain" accessible={false} />
    </View>
  );
}

const styles = StyleSheet.create({
  box: {
    overflow: 'hidden',
    alignItems: 'center',
    justifyContent: 'center',
  },
});
