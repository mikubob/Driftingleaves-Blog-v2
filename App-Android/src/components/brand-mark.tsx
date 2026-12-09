import { StyleSheet, Text, useColorScheme, View } from 'react-native';

import { Colors, Fonts } from '@/constants/theme';

type BrandMarkProps = {
  size?: number;
  invertInDark?: boolean;
};

/** 漂流叶 D↗ 品牌标志，沿用 Web 管理端圆角墨黑底与衬线字母基因。 */
export function BrandMark({ size = 48, invertInDark = true }: BrandMarkProps) {
  const isDark = useColorScheme() === 'dark';
  const inverted = isDark && invertInDark;
  const radius = Math.round(size * 0.25);
  const letterSize = Math.round(size * 0.56);
  const arrowSize = Math.max(10, Math.round(size * 0.24));

  return (
    <View
      accessible={false}
      style={[
        styles.box,
        {
          width: size,
          height: size,
          borderRadius: radius,
          backgroundColor: inverted ? Colors.dark.text : Colors.light.text,
        },
      ]}>
      <Text
        style={[
          styles.letter,
          {
            fontSize: letterSize,
            lineHeight: Math.round(letterSize * 1.15),
            color: inverted ? Colors.dark.textOnPrimary : Colors.light.textOnPrimary,
          },
        ]}>
        D
      </Text>
      <Text
        style={[
          styles.arrow,
          {
            fontSize: arrowSize,
            top: Math.max(2, Math.round(size * 0.06)),
            right: Math.max(4, Math.round(size * 0.1)),
            color: inverted ? Colors.dark.textMuted : Colors.dark.textSecondary,
          },
        ]}>
        ↗
      </Text>
    </View>
  );
}

const styles = StyleSheet.create({
  box: {
    alignItems: 'center',
    justifyContent: 'center',
    position: 'relative',
  },
  letter: {
    fontFamily: Fonts.serif,
    fontWeight: '600',
    marginRight: 3,
  },
  arrow: {
    position: 'absolute',
    fontFamily: Fonts.sans,
    fontWeight: '500',
  },
});
