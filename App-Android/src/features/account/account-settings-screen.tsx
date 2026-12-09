
import { Image } from 'expo-image';
import { router, type Href } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useState } from 'react';
import { StyleSheet, View } from 'react-native';

import { pickAdminFile, uploadDisplayImage } from '@/api/file';
import { readSystemList, systemRequest, type OAuthBinding } from '@/api/system';
import { AdminScreen } from '@/components/admin-screen';
import { AvatarPreviewModal } from '@/components/avatar-preview-modal';
import { BottomSheet } from '@/components/bottom-sheet';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ResourceEmptyCard } from '@/components/resource-state-view';
import { SegmentedControl } from '@/components/segmented-control';
import { ThemedText } from '@/components/themed-text';
import { ToastPill, type ToastTone } from '@/components/toast-pill';
import { Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { useUploadProgress } from '@/hooks/use-upload-progress';
import { FileUploadProgress } from '@/components/file-upload-progress';
import { apiBaseUrl } from '@/lib/api-client';
import { hasPermission, useSession, type Account } from '@/session/session';
import {
  Actions, EmailVerification, Fields, formatLocalTime, LoadState, Panel, useSystemAction, useSystemRead,
  validatePasswordInput, type ToastHandler, type Values,
} from '@/features/system/system-controls';
import { profileFields } from '@/features/system/system-resources';

/** 账号设置外层入口：会话切换时通过 generation 重置内部表单状态。 */
export default function AccountSettingsScreen() {
  const { state } = useSession();
  if (state.phase !== 'ready') return null;
  return <AccountSettings key={state.account.generation} account={state.account} />;
}

/** 账号设置主体：切换本人资料、密码与第三方绑定三个分区。 */
function AccountSettings({ account }: { account: Account }) {
  const colors = useTheme();
  const { browserBindingVersion } = useSession();
  const [section, setSection] = useState<'profile' | 'password' | 'bindings'>('profile');
  const [toast, setToast] = useState<{ text: string; tone: ToastTone }>();

  useEffect(() => {
    if (!toast) return;
    const timer = setTimeout(() => setToast(undefined), 3200);
    return () => clearTimeout(timer);
  }, [toast]);

  const showToast = useCallback((text: string, tone: ToastTone = 'success') => {
    setToast({ text, tone });
  }, []);

  return (
    <>
      <AdminScreen
        title="账号设置"
        leading={
          <PressableScale
            accessibilityRole="button"
            accessibilityLabel="返回"
            style={styles.back}
            onPress={() => (router.canGoBack() ? router.back() : router.replace('/me' as Href))}>
            <SymbolView
              name={{ ios: 'chevron.left', android: 'arrow_back' }}
              size={21}
              tintColor={colors.text}
              accessible={false}
            />
          </PressableScale>
        }>
        <SegmentedControl
          value={section}
          onChange={setSection}
          options={[
            { value: 'profile', label: '本人资料' },
            { value: 'password', label: '密码' },
            { value: 'bindings', label: '第三方绑定' },
          ]}
        />
        {section === 'profile' && <Profile key={account.revision} account={account} onToast={showToast} />}
        {section === 'password' && <Password account={account} onToast={showToast} />}
        {section === 'bindings' && <Bindings key={browserBindingVersion} generation={account.generation} onToast={showToast} />}
      </AdminScreen>
      <ToastPill message={toast?.text} tone={toast?.tone} />
    </>
  );
}

/** 本人资料表单：支持修改昵称、头像、简介与邮箱（变更邮箱需校验验证码）。 */
function Profile({ account, onToast }: { account: Account; onToast: ToastHandler }) {
  const colors = useTheme();
  const { revalidateAccount } = useSession();
  const { user, generation, revision } = account;
  const canUploadAvatar = hasPermission(account, 'blog:file:upload');
  const [values, setValues] = useState<Values>(() => ({
    nickname: user.nickname ?? '', email: user.email ?? '', avatar: user.avatar ?? '', intro: user.intro ?? '',
  }));
  const [uploadingAvatar, setUploadingAvatar] = useState(false);
  const [avatarViewerOpen, setAvatarViewerOpen] = useState(false);
  const { progress, trackUpload } = useUploadProgress();
  const action = useSystemAction(onToast);
  const onChange = (key: string, value: string) => setValues((current) => ({ ...current, [key]: value }));
  const email = values.email.trim();
  const emailChanged = email.toLowerCase() !== (user.email ?? '').toLowerCase();
  const avatarText = values.avatar.trim();
  const avatarPreview = avatarText
    ? avatarText.startsWith('/')
      ? `${apiBaseUrl}${avatarText}`
      : avatarText
    : undefined;

  /** 选择本地图片并上传为本人头像，成功后回填头像地址。 */
  async function uploadAvatar() {
    if (!canUploadAvatar || uploadingAvatar || action.busy) return;
    const picked = await pickAdminFile(generation, 'image');
    if (!picked) return;
    setUploadingAvatar(true);
    try {
      await action.run(async () => {
        const publicUrl = await trackUpload(picked.name, (onProgress) =>
          uploadDisplayImage(generation, picked.uri, 'AVATAR', onProgress),
        );
        onChange('avatar', publicUrl);
        setAvatarViewerOpen(false);
        onToast('头像已上传，保存资料后生效');
      });
    } finally {
      setUploadingAvatar(false);
    }
  }

  /** 组装资料变更并带版本提交 PATCH，成功后重新核验账号信息。 */
  function save() {
    void action.run(async () => {
      // 1. 仅在邮箱发生变化时附带邮箱与验证码字段，避免误触发邮箱校验。
      const body = {
        nickname: values.nickname.trim(),
        avatar: values.avatar.trim() || null,
        intro: values.intro.trim() || null,
        ...(emailChanged ? { email: email || null, emailCode: values.emailCode?.trim() || undefined } : {}),
      };
      // 2. 提交资料更新并刷新会话中的账号快照。
      await systemRequest(generation, 'PATCH', '/me/profile', body, revision);
      await revalidateAccount();
      onToast('资料已保存');
    });
  }

  return (
    <>
      <Panel>
        <View style={styles.avatarRow}>
          <PressableScale
            accessibilityRole="button"
            accessibilityLabel={canUploadAvatar ? '查看或更换头像' : '查看头像'}
            onPress={() => setAvatarViewerOpen(true)}
            style={styles.avatarTouch}>
            {avatarPreview ? (
              <Image
                source={{ uri: avatarPreview }}
                style={[styles.avatarPreview, { borderColor: colors.border }]}
                contentFit="cover"
                accessible={false}
              />
            ) : (
              <View style={[styles.avatarPlaceholder, { backgroundColor: colors.backgroundElement }]}>
                <SymbolView
                  name={{ ios: 'person.crop.circle', android: 'person' }}
                  size={28}
                  tintColor={colors.textMuted}
                  accessible={false}
                />
              </View>
            )}
            {canUploadAvatar && (
              <View style={[styles.avatarBadge, { backgroundColor: colors.surface, borderColor: colors.border }]}>
                <SymbolView
                  name={{ ios: 'camera.fill', android: 'photo_camera' }}
                  size={12}
                  tintColor={colors.textSecondary}
                  accessible={false}
                />
              </View>
            )}
          </PressableScale>
          <View style={styles.avatarMeta}>
            <ThemedText type="smallBold" numberOfLines={1}>{values.nickname.trim() || user.username}</ThemedText>
            <ThemedText type="small" themeColor="textSecondary">@{user.username}</ThemedText>
          </View>
        </View>
        <FileUploadProgress progress={progress} />
        <Fields fields={profileFields} values={values} onChange={onChange} disabled={action.busy || uploadingAvatar} />
        {!!email && emailChanged && (
          <EmailVerification {...{ generation, values, onChange, email, onToast }} path="/me/email-change-code" disabled={action.busy} />
        )}
        <Actions>
          <ActionButton label="保存资料" onPress={save} loading={action.busy} disabled={uploadingAvatar} />
          {action.feedback?.failed && <ActionButton label="重新核验账号" variant="secondary" onPress={() => void revalidateAccount()} />}
        </Actions>
      </Panel>
      <AvatarPreviewModal
        visible={avatarViewerOpen}
        uri={avatarPreview}
        filename={`avatar_${user.username}`}
        canUpload={canUploadAvatar}
        uploading={uploadingAvatar}
        onUpload={() => void uploadAvatar()}
        onSaved={(message) => onToast(message, 'success')}
        onError={(message) => onToast(message, 'error')}
        onClose={() => setAvatarViewerOpen(false)}
      />
    </>
  );
}

/** 密码管理表单：支持设置新密码或清除已有密码。 */
function Password({ account, onToast }: { account: Account; onToast: ToastHandler }) {
  const colors = useTheme();
  const { revalidateAccount } = useSession();
  const [values, setValues] = useState<Values>({});
  const [confirmMode, setConfirmMode] = useState<'save' | 'clear' | null>(null);
  const action = useSystemAction(onToast);
  const hasPassword = account.user.hasPassword;

  /** 校验表单并弹出底部确认抽屉。 */
  function requestChange(clear: boolean) {
    if (!clear) {
      const passwordError = validatePasswordInput(values.newPassword ?? '');
      if (passwordError) {
        onToast(passwordError, 'error');
        return;
      }
      if (values.newPassword !== values.confirmPassword) {
        onToast('两次输入的新密码不一致', 'error');
        return;
      }
    }
    setConfirmMode(clear ? 'clear' : 'save');
  }

  /** 提交设置或清除密码，成功后令当前账号全部会话退出。 */
  function executeChange() {
    if (!confirmMode) return;
    const clear = confirmMode === 'clear';
    setConfirmMode(null);
    const currentPassword = hasPassword ? values.currentPassword : undefined;
    const body = clear ? { currentPassword } : { currentPassword, newPassword: values.newPassword };
    const notice = clear ? '密码已清除，请重新登录' : '密码已更新，请使用新密码重新登录';
    void action.run(async () => {
      await systemRequest(account.generation, clear ? 'DELETE' : 'PUT', '/me/password', body);
      setValues({});
      await revalidateAccount(notice);
    });
  }

  return (
    <>
      <Panel>
        <ThemedText type="smallBold">{hasPassword ? '已设置密码' : '未设置密码'}</ThemedText>
        <Fields fields={[
          ...(hasPassword ? [{ key: 'currentPassword', label: '当前密码', secure: true }] : []),
          { key: 'newPassword', label: '新密码（8～64 字符，不超过 72 字节）', secure: true },
          { key: 'confirmPassword', label: '确认新密码', secure: true },
        ]} values={values} disabled={action.busy}
          onChange={(key, value) => {
            setValues((current) => ({ ...current, [key]: value }));
          }} />
        <Actions>
          <ActionButton
            label={hasPassword ? '修改密码' : '设置密码'}
            disabled={!values.newPassword || !values.confirmPassword || (hasPassword && !values.currentPassword) || action.busy}
            onPress={() => requestChange(false)}
          />
          {hasPassword && <ActionButton label="清除密码" variant="danger" disabled={!values.currentPassword || action.busy}
            onPress={() => requestChange(true)} />}
        </Actions>
      </Panel>
      {confirmMode && (
        <BottomSheet
          title={confirmMode === 'clear' ? '清除密码' : hasPassword ? '修改密码' : '设置密码'}
          compact
          close={() => setConfirmMode(null)}>
          <View
            style={[
              styles.warnBox,
              {
                backgroundColor: confirmMode === 'clear' ? colors.dangerSoft : colors.commentSoft,
                borderColor: confirmMode === 'clear' ? colors.dangerBorder : colors.commentBorder,
              },
            ]}>
            <ThemedText type="small" themeColor={confirmMode === 'clear' ? 'danger' : 'comment'}>
              {confirmMode === 'clear'
                ? '清除密码后将无法使用密码登录管理端，且该账号的所有会话都将退出。'
                : '成功后，该账号的所有会话都将退出，需要使用新密码重新登录。'}
            </ThemedText>
          </View>
          <View style={styles.sheetActions}>
            <ActionButton label="取消" variant="secondary" onPress={() => setConfirmMode(null)} style={styles.sheetButton} />
            <ActionButton
              label={confirmMode === 'clear' ? '确认清除' : '确认提交'}
              variant={confirmMode === 'clear' ? 'danger' : 'primary'}
              onPress={executeChange}
              style={styles.sheetButton}
            />
          </View>
        </BottomSheet>
      )}
    </>
  );
}

/** 查看和解除第三方账号绑定。 */
function Bindings({ generation, onToast }: { generation: string; onToast: ToastHandler }) {
  const colors = useTheme();
  const { revalidateAccount } = useSession();
  const load = useCallback(() => readSystemList<OAuthBinding>(generation, '/me/oauth-bindings'), [generation]);
  const result = useSystemRead(load);
  const action = useSystemAction(onToast);
  const [confirmUnbind, setConfirmUnbind] = useState<{ source: string; name: string } | null>(null);
  if (!result.data) return <LoadState {...result} />;
  const platformNames: Record<string, string> = { GITHUB: 'GitHub', GITEE: 'Gitee', QQ: 'QQ' };

  function executeUnbind() {
    if (!confirmUnbind) return;
    const { source } = confirmUnbind;
    setConfirmUnbind(null);
    void action.run(async () => {
      await systemRequest(generation, 'DELETE', `/me/oauth-bindings/${source}`);
      await revalidateAccount('第三方绑定已解除，请重新登录');
    });
  }

  return (
    <>
      {result.data.length === 0 && (
        <ResourceEmptyCard icon={{ ios: 'link', android: 'link' }} title="暂无第三方账号绑定" />
      )}
      {result.data.map((binding) => {
        const name = platformNames[binding.source] ?? binding.source;
        return (
          <Panel key={binding.source}>
            <ThemedText type="smallBold">{name}</ThemedText>
            <ThemedText type="small" themeColor="textSecondary">
              绑定于 {formatLocalTime(binding.createTime) || '—'}
            </ThemedText>
            <ActionButton
              label="解绑"
              variant="danger"
              disabled={action.busy}
              onPress={() => setConfirmUnbind({ source: binding.source, name })}
            />
          </Panel>
        );
      })}
      {confirmUnbind && (
        <BottomSheet title={`解绑 ${confirmUnbind.name}？`} compact close={() => setConfirmUnbind(null)}>
          <View style={[styles.warnBox, { backgroundColor: colors.dangerSoft, borderColor: colors.dangerBorder }]}>
            <ThemedText type="small" themeColor="danger">
              解绑成功后，该账号的所有会话都将退出，需要重新登录。
            </ThemedText>
          </View>
          <View style={styles.sheetActions}>
            <ActionButton label="取消" variant="secondary" onPress={() => setConfirmUnbind(null)} style={styles.sheetButton} />
            <ActionButton label="确认解绑" variant="danger" onPress={executeUnbind} style={styles.sheetButton} />
          </View>
        </BottomSheet>
      )}
    </>
  );
}

const styles = StyleSheet.create({
  back: { width: 40, height: 40, alignItems: 'center', justifyContent: 'center', borderRadius: Radii.control },
  avatarRow: { flexDirection: 'row', alignItems: 'center', gap: 12 },
  avatarTouch: { position: 'relative' },
  avatarPreview: { width: 64, height: 64, borderRadius: 32, borderWidth: 1 },
  avatarPlaceholder: { width: 64, height: 64, borderRadius: 32, alignItems: 'center', justifyContent: 'center' },
  avatarBadge: {
    position: 'absolute',
    right: -2,
    bottom: -2,
    width: 24,
    height: 24,
    borderRadius: 12,
    borderWidth: 1,
    alignItems: 'center',
    justifyContent: 'center',
  },
  avatarMeta: { flex: 1, gap: 4, alignItems: 'flex-start' },
  warnBox: { borderRadius: Radii.control, borderWidth: 1, padding: 12 },
  sheetActions: { flexDirection: 'row', gap: 12 },
  sheetButton: { flex: 1 },
});
