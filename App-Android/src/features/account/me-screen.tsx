import { SymbolView } from 'expo-symbols';
import { useEffect, useState } from 'react';
import {
  ActivityIndicator,
  Linking,
  PermissionsAndroid,
  Platform,
  Pressable,
  StyleSheet,
  useColorScheme,
  View,
} from 'react-native';

import { AdminBadge } from '@/components/admin-badge';
import { AdminScreen } from '@/components/admin-screen';
import { BottomSheet } from '@/components/bottom-sheet';
import { ElasticSwitch } from '@/components/elastic-switch';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ThemedText } from '@/components/themed-text';
import { ToastPill, type ToastTone } from '@/components/toast-pill';
import type { ReviewQueue } from '@/constants/review-queues';
import { cardShadow, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { apiBaseUrl } from '@/lib/api-client';
import { useSession } from '@/session/session';

import { getAppBuildInfo } from '../../../modules/app-build-info';

/** 我的页面：采用 Apple Inset Grouped 分组列表呈现账号、提醒、小组件与应用信息。 */
export default function MeScreen() {
  const colors = useTheme();
  const scheme = useColorScheme();
  const isDark = scheme === 'dark';
  const { versionName, buildNumber } = getAppBuildInfo();
  const { state, signOut, summary, refreshing, refreshSummary, changeWidgetNumbers, changeReviewReminder } =
    useSession();
  const [saving, setSaving] = useState(false);
  const [confirmSignOut, setConfirmSignOut] = useState(false);
  const [toast, setToast] = useState<{ text: string; tone: ToastTone }>();

  useEffect(() => {
    if (!toast) return;
    const timer = setTimeout(() => setToast(undefined), 3200);
    return () => clearTimeout(timer);
  }, [toast]);

  async function toggleReminder(queue: ReviewQueue, enabled: boolean) {
    setSaving(true);
    try {
      await changeReviewReminder(queue, enabled);
      if (enabled && Platform.OS === 'android' && Platform.Version >= 33 && !summary?.reminders?.notificationsAllowed) {
        await PermissionsAndroid.request(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS);
        await refreshSummary();
      }
      setToast({
        text: `${queue === 'comments' ? '待审评论提醒' : '待审留言提醒'}已${enabled ? '开启' : '关闭'}`,
        tone: 'success',
      });
    } catch {
      setToast({ text: '未能更新提醒设置，请重试', tone: 'error' });
    } finally {
      setSaving(false);
    }
  }

  async function toggleWidgetNumbers(show: boolean) {
    setSaving(true);
    try {
      await changeWidgetNumbers(show);
      setToast({ text: show ? '桌面数字已显示' : '桌面数字已隐藏', tone: 'success' });
    } catch {
      setToast({ text: '未能保存桌面设置，请重试', tone: 'error' });
    } finally {
      setSaving(false);
    }
  }

  if (state.phase !== 'ready') return null;
  const { user } = state.account;
  const accountName = user.nickname || user.username;
  const host = apiBaseUrl.replace(/^https?:\/\//, '').replace(/\/$/, '');

  return (
    <View style={styles.root}>
      <AdminScreen title="我的">
        <View
          style={[
            styles.profileCard,
            { backgroundColor: colors.surface, borderColor: colors.hairline },
            cardShadow(isDark),
          ]}>
          <View style={[styles.avatar, { backgroundColor: colors.text }]}>
            <ThemedText themeColor="textOnPrimary" style={styles.avatarText}>
              {Array.from(accountName)[0]}
            </ThemedText>
          </View>
          <View style={styles.account}>
            <ThemedText style={styles.accountName} numberOfLines={1}>
              {accountName}
            </ThemedText>
            {user.username !== accountName && (
              <ThemedText type="small" themeColor="textSecondary" numberOfLines={1}>
                @{user.username}
              </ThemedText>
            )}
            {!!host && (
              <View style={[styles.siteBadge, { backgroundColor: colors.backgroundElement }]}>
                <ThemedText type="code" themeColor="textSecondary" numberOfLines={1}>
                  {host}
                </ThemedText>
              </View>
            )}
          </View>
        </View>

        <View style={styles.section}>
          <ThemedText accessibilityRole="header" type="caption" themeColor="textSecondary" style={styles.heading}>
            提醒与后台检查
          </ThemedText>
          <View
            style={[
              styles.group,
              { backgroundColor: colors.surface, borderColor: colors.hairline },
              cardShadow(isDark),
            ]}>
            {(
              [
                ['comments', '待审评论提醒', '新增待审评论时通知'],
                ['messages', '待审留言提醒', '通知只显示私密留言的数量'],
              ] as const
            ).map(([queue, label, subtitle], index) => (
              <View key={queue}>
                {index > 0 && <View style={[styles.divider, { backgroundColor: colors.hairline }]} />}
                <View style={styles.setting}>
                  <View style={styles.settingText}>
                    <ThemedText type="smallBold">{label}</ThemedText>
                    <ThemedText type="caption" themeColor="textMuted">
                      {subtitle}
                    </ThemedText>
                  </View>
                  <ElasticSwitch
                    accessibilityLabel={label}
                    disabled={saving || !summary?.reminders}
                    onValueChange={(enabled) => void toggleReminder(queue, enabled)}
                    value={summary?.reminders?.[queue] ?? false}
                  />
                </View>
              </View>
            ))}

            <View style={[styles.divider, { backgroundColor: colors.hairline }]} />
            <Pressable
              accessibilityRole="button"
              onPress={() => void Linking.openSettings()}
              style={({ pressed }) => [styles.setting, pressed && { backgroundColor: colors.primarySoft }]}>
              <ThemedText type="smallBold" style={styles.rowLabel}>
                系统通知权限
              </ThemedText>
              <View style={styles.rowRight}>
                <AdminBadge
                  label={summary?.reminders?.notificationsAllowed ? '已允许' : '未允许'}
                  tone={summary?.reminders?.notificationsAllowed ? 'success' : 'neutral'}
                  dot
                />
                <SymbolView
                  name={{ ios: 'chevron.right', android: 'chevron_right' }}
                  size={15}
                  tintColor={colors.textMuted}
                  accessible={false}
                />
              </View>
            </Pressable>

            <View style={[styles.divider, { backgroundColor: colors.hairline }]} />
            <Pressable
              accessibilityRole="button"
              disabled={refreshing}
              onPress={() => void refreshSummary()}
              style={({ pressed }) => [styles.setting, pressed && { backgroundColor: colors.primarySoft }]}>
              <ThemedText type="smallBold">{refreshing ? '检查中' : '立即检查'}</ThemedText>
              {refreshing ? (
                <ActivityIndicator size="small" color={colors.text} />
              ) : (
                <SymbolView
                  name={{ ios: 'arrow.clockwise', android: 'refresh' }}
                  size={16}
                  tintColor={colors.textSecondary}
                  accessible={false}
                />
              )}
            </Pressable>
          </View>
        </View>

        <View style={styles.section}>
          <ThemedText accessibilityRole="header" type="caption" themeColor="textSecondary" style={styles.heading}>
            桌面小组件
          </ThemedText>
          <View
            style={[
              styles.group,
              { backgroundColor: colors.surface, borderColor: colors.hairline },
              cardShadow(isDark),
            ]}>
            <View style={styles.setting}>
              <ThemedText type="smallBold" style={styles.rowLabel}>
                桌面展示数字
              </ThemedText>
              <ElasticSwitch
                accessibilityLabel="桌面展示数字"
                disabled={saving || summary?.showNumbers === undefined}
                onValueChange={(show) => void toggleWidgetNumbers(show)}
                value={summary?.showNumbers ?? false}
              />
            </View>
          </View>
        </View>

        <View style={styles.section}>
          <ThemedText accessibilityRole="header" type="caption" themeColor="textSecondary" style={styles.heading}>
            应用与原生信息
          </ThemedText>
          <View
            style={[
              styles.group,
              { backgroundColor: colors.surface, borderColor: colors.hairline },
              cardShadow(isDark),
            ]}>
            <View style={styles.infoRow}>
              <ThemedText type="small">系统外观 · {isDark ? '深色' : '浅色'}</ThemedText>
            </View>
            <View style={[styles.divider, { backgroundColor: colors.hairline }]} />
            <View style={styles.infoRow}>
              <ThemedText type="small">
                版本与构建 · {versionName}（构建号 {buildNumber}）
              </ThemedText>
            </View>
          </View>
        </View>

        <PressableScale
          accessibilityRole="button"
          accessibilityLabel="退出当前会话"
          onPress={() => setConfirmSignOut(true)}
          style={[
            styles.signOutCard,
            { backgroundColor: colors.surface, borderColor: colors.hairline },
            cardShadow(isDark),
          ]}>
          <ThemedText themeColor="danger" style={styles.signOutText}>
            退出当前会话
          </ThemedText>
        </PressableScale>
      </AdminScreen>

      {confirmSignOut && (
        <BottomSheet title="退出当前会话" compact close={() => setConfirmSignOut(false)}>
          <View
            style={[
              styles.warnBox,
              { backgroundColor: colors.dangerSoft, borderColor: colors.dangerBorder },
            ]}>
            <ThemedText type="small" themeColor="danger">
              退出后需要重新登录。离线时只能退出本机。
            </ThemedText>
          </View>
          <View style={styles.sheetActions}>
            <ActionButton
              label="取消"
              variant="secondary"
              onPress={() => setConfirmSignOut(false)}
              style={styles.sheetButton}
            />
            <ActionButton
              label="退出"
              variant="danger"
              onPress={() => {
                setConfirmSignOut(false);
                void signOut();
              }}
              style={styles.sheetButton}
            />
          </View>
        </BottomSheet>
      )}

      <ToastPill message={toast?.text} tone={toast?.tone} />
    </View>
  );
}

const styles = StyleSheet.create({
  root: {
    flex: 1,
  },
  profileCard: {
    borderRadius: Radii.card,
    borderWidth: 1,
    padding: 13,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
  },
  avatar: {
    width: 48,
    height: 48,
    borderRadius: 24,
    alignItems: 'center',
    justifyContent: 'center',
    flexShrink: 0,
  },
  avatarText: {
    fontSize: 20,
    fontWeight: '700',
  },
  account: {
    flex: 1,
    minWidth: 0,
    gap: 3,
  },
  accountName: {
    fontSize: 17,
    lineHeight: 22,
    fontWeight: '700',
  },
  siteBadge: {
    alignSelf: 'flex-start',
    maxWidth: '100%',
    paddingHorizontal: 8,
    paddingVertical: 2,
    borderRadius: Radii.pill,
  },
  section: {
    gap: 5,
  },
  heading: {
    paddingHorizontal: 6,
  },
  group: {
    borderRadius: Radii.card,
    borderWidth: 1,
    overflow: 'hidden',
  },
  setting: {
    minHeight: 48,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 14,
    paddingVertical: 4,
    gap: 10,
  },
  settingText: {
    flex: 1,
    minWidth: 0,
    gap: 1,
  },
  rowLabel: {
    flex: 1,
    flexShrink: 1,
    minWidth: 0,
  },
  rowRight: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
    flexShrink: 0,
  },
  infoRow: {
    minHeight: 42,
    justifyContent: 'center',
    paddingHorizontal: 14,
    paddingVertical: 9,
  },
  divider: {
    height: StyleSheet.hairlineWidth,
    marginLeft: 14,
  },
  signOutCard: {
    minHeight: 48,
    borderRadius: Radii.card,
    borderWidth: 1,
    alignItems: 'center',
    justifyContent: 'center',
  },
  signOutText: {
    fontSize: 15,
    fontWeight: '600',
  },
  warnBox: {
    borderRadius: Radii.control,
    borderWidth: 1,
    padding: 12,
  },
  sheetActions: {
    flexDirection: 'row',
    gap: 10,
    marginTop: 4,
  },
  sheetButton: {
    flex: 1,
  },
});
