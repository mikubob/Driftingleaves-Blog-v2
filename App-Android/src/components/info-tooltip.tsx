import { Host, RNHostView, Text, TooltipBox, type TooltipBoxRef } from '@expo/ui/jetpack-compose';
import { SymbolView } from 'expo-symbols';
import { useRef } from 'react';
import { Alert, Platform, StyleSheet, useWindowDimensions } from 'react-native';

import { PressableScale } from '@/components/pressable-scale';
import { useTheme } from '@/hooks/use-theme';

/** 轻量化信息图标触发器，保持 48dp 触控范围且不抢占表单视觉层级。 */
function InfoTrigger({ title, onPress }: { title: string; onPress: () => void }) {
  const colors = useTheme();
  const { fontScale } = useWindowDimensions();
  const symbolBox = Platform.OS === 'ios' ? 18 : Math.ceil(18 * Math.max(1, fontScale));

  return (
    <PressableScale
      accessibilityRole="button"
      accessibilityLabel={title}
      hitSlop={12}
      onPress={onPress}
      style={styles.trigger}>
      <SymbolView
        name={{ ios: 'info.circle', android: 'info', web: 'info' }}
        size={18}
        tintColor={colors.textMuted}
        accessible={false}
        style={{ width: symbolBox, height: symbolBox }}
      />
    </PressableScale>
  );
}

/**
 * 行内帮助提示
 * 点击信息图标后显示字段说明，避免在表单中常驻大段文字。
 */
export function InfoTooltip({ title, message }: { title: string; message: string }) {
  const tooltip = useRef<TooltipBoxRef>(null);
  const colors = useTheme();

  if (Platform.OS !== 'android') {
    return <InfoTrigger title={title} onPress={() => Alert.alert(title, message)} />;
  }

  return (
    <Host matchContents colorScheme={colors.isDark ? 'dark' : 'light'}>
      <TooltipBox ref={tooltip} focusable isPersistent enableUserInput={false}>
        <TooltipBox.RichTooltip containerColor={colors.surface} contentColor={colors.text}>
          <TooltipBox.RichTooltip.Text>
            <Text color={colors.text}>{message}</Text>
          </TooltipBox.RichTooltip.Text>
        </TooltipBox.RichTooltip>
        <RNHostView matchContents>
          <InfoTrigger title={title} onPress={() => void tooltip.current?.show()} />
        </RNHostView>
      </TooltipBox>
    </Host>
  );
}

const styles = StyleSheet.create({
  trigger: {
    width: 24,
    height: 24,
    borderRadius: 12,
    alignItems: 'center',
    justifyContent: 'center',
  },
});
