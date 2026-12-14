import { Image } from 'expo-image';
import { router, useFocusEffect } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useState } from 'react';
import {
  ActivityIndicator,
  AppState,
  Linking,
  PermissionsAndroid,
  Platform,
  Pressable,
  StyleSheet,
  View,
} from 'react-native';

import { readWidgetPlacement, requestWidgetPin } from '@/api/summary';
import { AdminBadge } from '@/components/admin-badge';
import { AdminScreen } from '@/components/admin-screen';
import { BottomSheet } from '@/components/bottom-sheet';
import { ElasticSwitch } from '@/components/elastic-switch';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ThemedText } from '@/components/themed-text';
import { ToastPill, type ToastTone } from '@/components/toast-pill';
import type { ReviewQueue } from '@/constants/review-queues';
import { cardShadow, Radii } from '@/constants/theme';
import { useAppearance, useTheme, type ThemePreference } from '@/hooks/use-theme';
import { apiBaseUrl, isSessionEnded, sessionErrorText } from '@/lib/api-client';
import { canBrowseReview, useSession } from '@/session/session';

import { getAppBuildInfo } from '../../../modules/app-build-info';

const appearanceLabels: Record<ThemePreference, string> = {
  system: '跟随系统',
  light: '浅色',
  dark: '深色',
};

/** 我的页面：采用 Apple Inset Grouped 分组列表呈现账号、提醒、小组件与应用信息。 */
export default function MeScreen() {
  const colors = useTheme();
  const isDark = colors.isDark;
  const { preference, changePreference } = useAppearance();
  const { versionName, buildNumber } = getAppBuildInfo();
  const { state, signOut, restore, summary, refreshing, refreshSummary, changeWidgetNumbers, changeReviewReminder } =
    useSession();
  const [saving, setSaving] = useState(false);
  const [confirmSignOut, setConfirmSignOut] = useState(false);
  const [appearanceOpen, setAppearanceOpen] = useState(false);
  const [savingAppearance, setSavingAppearance] = useState(false);
  const [appearanceError, setAppearanceError] = useState('');
  const [toast, setToast] = useState<{ text: string; tone: ToastTone }>();
  const [widgetPlacement, setWidgetPlacement] = useState<ReturnType<typeof readWidgetPlacement> | null>(null);
  const [requestingWidget, setRequestingWidget] = useState(false);
  const [widgetPinFailed, setWidgetPinFailed] = useState(false);

  useFocusEffect(
    useCallback(() => {
      function refreshWidgetPlacement() {
        try {
          setWidgetPlacement(readWidgetPlacement());
        } catch {
          setWidgetPlacement(null);
        }
      }

      refreshWidgetPlacement();
      const listener = AppState.addEventListener('change', (status) => {
        if (status === 'active') refreshWidgetPlacement();
      });
      return () => listener.remove();
    }, []),
  );

  useEffect(() => {
    if (!toast) return;
    const timer = setTimeout(() => setToast(undefined), 3200);
    return () => clearTimeout(timer);
  }, [toast]);

  /** 切换待审队列提醒开关，Android 13 及以上首次开启时请求系统通知权限。 */
  async function toggleReminder(queue: ReviewQueue, enabled: boolean) {
    setSaving(true);
    try {
      // 1. 持久化当前队列的提醒开关状态。
      await changeReviewReminder(queue, enabled);
      // 2. 开启提醒且系统尚未授予通知权限时，补发 Android 通知权限申请并刷新摘要。
      if (enabled && Platform.OS === 'android' && Platform.Version >= 33 && !summary?.reminders?.notificationsAllowed) {
        await PermissionsAndroid.request(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS);
        await refreshSummary();
      }
      // 3. 提示用户最新开关状态。
      setToast({
        text: `${queue === 'comments' ? '待审评论提醒' : '待审留言提醒'}已${enabled ? '开启' : '关闭'}`,
        tone: 'success',
      });
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setToast({ text: sessionErrorText(failure, '未能更新提醒设置，请重试'), tone: 'error' });
    } finally {
      setSaving(false);
    }
  }

  /** 切换桌面小组件是否展示待审数字。 */
  async function toggleWidgetNumbers(show: boolean) {
    setSaving(true);
    try {
      await changeWidgetNumbers(show);
      setToast({ text: show ? '桌面数字已显示' : '桌面数字已隐藏', tone: 'success' });
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setToast({ text: sessionErrorText(failure, '未能保存桌面设置，请重试'), tone: 'error' });
    } finally {
      setSaving(false);
    }
  }

  /** 请求系统将桌面小组件固定到主屏幕，不支持或失败时展示手动添加引导。 */
  async function addWidget() {
    setRequestingWidget(true);
    setWidgetPinFailed(false);
    try {
      if (await requestWidgetPin()) {
        setToast({ text: '请在系统弹窗中确认添加', tone: 'neutral' });
      } else {
        setWidgetPinFailed(true);
      }
    } catch {
      setWidgetPinFailed(true);
    } finally {
      setRequestingWidget(false);
    }
  }

  async function selectAppearance(value: ThemePreference) {
    if (value === preference) {
      setAppearanceOpen(false);
      return;
    }
    setSavingAppearance(true);
    setAppearanceError('');
    try {
      await changePreference(value);
      setAppearanceOpen(false);
    } catch {
      setAppearanceError('未能保存外观主题，请重试');
    } finally {
      setSavingAppearance(false);
    }
  }

  if (state.phase !== 'ready') return null;
  let widgetStatus = '暂时无法读取桌面小组件状态';
  if (widgetPlacement?.registered) {
    widgetStatus = widgetPlacement.count > 0 ? `已添加 ${widgetPlacement.count} 个` : '尚未添加';
  } else if (widgetPlacement) {
    widgetStatus = '当前安装未登记桌面小组件';
  }
  const { user } = state.account;
  const accountName = user.nickname || user.username;
  const host = apiBaseUrl.replace(/^https?:\/\//, '').replace(/\/$/, '');
  const avatarUri = user.avatar
    ? user.avatar.startsWith('/')
      ? `${apiBaseUrl}${user.avatar}`
      : user.avatar
    : undefined;
  const reminderItems = (
    [
      ['comments', '待审评论提醒', '新增待审评论时通知'],
      ['messages', '待审留言提醒', '通知只显示私密留言的数量'],
    ] as const
  ).filter(([queue]) => canBrowseReview(state.account, queue));

  return (
    <View style={styles.root}>
      <AdminScreen title="我的">
        <PressableScale
          accessibilityRole="button"
          accessibilityLabel={`${accountName}，账号设置`}
          onPress={() => router.push('/account-settings')}
          style={[
            styles.profileCard,
            { backgroundColor: colors.surface, borderColor: colors.hairline },
            cardShadow(isDark),
          ]}>
          <View style={[styles.avatar, { backgroundColor: colors.action }]}>
            {avatarUri ? (
              <Image source={{ uri: avatarUri }} style={styles.avatarImage} contentFit="cover" accessible={false} />
            ) : (
              <ThemedText style={[styles.avatarText, { color: colors.actionText }]}>
                {Array.from(accountName)[0]}
              </ThemedText>
            )}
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
          <SymbolView
            name={{ ios: 'chevron.right', android: 'chevron_right' }}
            size={16}
            tintColor={colors.textMuted}
            accessible={false}
          />
        </PressableScale>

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
            {reminderItems.map(([queue, label, subtitle], index) => (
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

            {reminderItems.length > 0 && <View style={[styles.divider, { backgroundColor: colors.hairline }]} />}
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
            {widgetPlacement?.registered && widgetPlacement.pinSupported && (
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="添加桌面小组件"
                onPress={() => void addWidget()}
                disabled={requestingWidget}
                style={styles.setting}>
                <ThemedText type="smallBold" style={styles.rowLabel}>
                  添加桌面小组件
                </ThemedText>
                <SymbolView
                  name={{ ios: 'plus', android: 'add' }}
                  size={16}
                  tintColor={colors.textSecondary}
                  accessible={false}
                />
              </Pressable>
            )}
            <View style={styles.infoRow}>
              <ThemedText type="caption" themeColor="textSecondary">
                {widgetStatus}
              </ThemedText>
              {widgetPlacement?.registered && (!widgetPlacement.pinSupported || widgetPinFailed) && (
                <ThemedText type="caption" themeColor="textSecondary">
                  长按桌面空白处，打开小组件列表，选择「漂流叶待办」。
                </ThemedText>
              )}
            </View>
            <View style={[styles.divider, { backgroundColor: colors.hairline }]} />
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
            <Pressable
              accessibilityRole="button"
              accessibilityLabel={`外观主题，${appearanceLabels[preference]}`}
              onPress={() => {
                setAppearanceError('');
                setAppearanceOpen(true);
              }}
              style={({ pressed }) => [styles.setting, pressed && { backgroundColor: colors.primarySoft }]}>
              <ThemedText type="smallBold" style={styles.rowLabel}>外观主题</ThemedText>
              <ThemedText type="small" themeColor="textSecondary">{appearanceLabels[preference]}</ThemedText>
              <SymbolView
                name={{ ios: 'chevron.right', android: 'chevron_right' }}
                size={16}
                tintColor={colors.textMuted}
                accessible={false}
              />
            </Pressable>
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

      {appearanceOpen && (
        <BottomSheet title="外观主题" compact close={() => setAppearanceOpen(false)} dismissDisabled={savingAppearance}>
          {(Object.keys(appearanceLabels) as ThemePreference[]).map((value) => {
            const selected = preference === value;
            return (
              <PressableScale
                key={value}
                accessibilityRole="radio"
                accessibilityState={{ checked: selected, disabled: savingAppearance }}
                disabled={savingAppearance}
                onPress={() => void selectAppearance(value)}
                style={[
                  styles.setting,
                  styles.themeOption,
                  {
                    backgroundColor: selected ? colors.backgroundSelected : colors.surface,
                    borderColor: selected ? colors.selectionBorder : colors.border,
                  },
                ]}>
                <ThemedText type="smallBold" themeColor={selected ? 'info' : 'text'}>
                  {appearanceLabels[value]}
                </ThemedText>
                {selected && (
                  <SymbolView
                    name={{ ios: 'checkmark', android: 'check' }}
                    size={18}
                    tintColor={colors.info}
                    accessible={false}
                  />
                )}
              </PressableScale>
            );
          })}
          {!!appearanceError && (
            <ThemedText accessibilityLiveRegion="polite" type="small" themeColor="danger">
              {appearanceError}
            </ThemedText>
          )}
        </BottomSheet>
      )}

      {confirmSignOut && (
        <BottomSheet hideCloseButton title="退出当前会话" compact close={() => setConfirmSignOut(false)}>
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
    padding: 16,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
  },
  avatar: {
    width: 48,
    height: 48,
    borderRadius: 24,
    overflow: 'hidden',
    alignItems: 'center',
    justifyContent: 'center',
    flexShrink: 0,
  },
  avatarImage: {
    width: '100%',
    height: '100%',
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
  themeOption: {
    borderRadius: Radii.control,
    borderWidth: StyleSheet.hairlineWidth,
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
