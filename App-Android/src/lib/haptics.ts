/**
 * 移动端触觉反馈
 * 按选择、点按和操作结果区分触感，设备不支持或调用失败时不影响业务操作。
 */
import * as Haptics from 'expo-haptics';
import { Platform } from 'react-native';

const enabled = Platform.OS === 'ios' || Platform.OS === 'android';

/** 轻柔选择触感：用于开关切换、分段滑块与页签切换。 */
export function hapticSelection() {
  if (!enabled) return;
  void Haptics.selectionAsync().catch(() => {});
}

/** 轻度点按触感：用于抽屉停靠切换、主操作按钮及滑动展开。 */
export function hapticLight() {
  if (!enabled) return;
  void Haptics.impactAsync(Haptics.ImpactFeedbackStyle.Light).catch(() => {});
}

/** 中度强调触感：用于删除、驳回等高影响操作入口。 */
export function hapticMedium() {
  if (!enabled) return;
  void Haptics.impactAsync(Haptics.ImpactFeedbackStyle.Medium).catch(() => {});
}

/** 结果通知触感：用于通过、驳回或操作失败等明确结果反馈。 */
export function hapticNotification(kind: 'success' | 'warning' | 'error') {
  if (!enabled) return;
  const type =
    kind === 'success'
      ? Haptics.NotificationFeedbackType.Success
      : kind === 'warning'
        ? Haptics.NotificationFeedbackType.Warning
        : Haptics.NotificationFeedbackType.Error;
  void Haptics.notificationAsync(type).catch(() => {});
}
