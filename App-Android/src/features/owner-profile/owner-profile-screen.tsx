import { router, useFocusEffect } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useRef, useState } from 'react';
import { Image, StyleSheet, TextInput, View } from 'react-native';

import { readSiteOwnerProfile, saveSiteOwnerProfile, type SiteOwnerProfile } from '@/api/config';
import { pickAdminFile, uploadDisplayImage } from '@/api/file';
import { AdminScreen } from '@/components/admin-screen';
import { ImagePreviewModal } from '@/components/image-preview-modal';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ResourceErrorCard, ResourceListSkeleton } from '@/components/resource-state-view';
import { ThemedText } from '@/components/themed-text';
import { InfoTooltip } from '@/components/info-tooltip';
import { ToastPill, type ToastTone } from '@/components/toast-pill';
import { DASHBOARD_HREF } from '@/constants/routes';
import { cardShadow, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { useUploadProgress } from '@/hooks/use-upload-progress';
import { FileUploadProgress } from '@/components/file-upload-progress';
import { apiBaseUrl, isSessionEnded, SessionError, sessionErrorText } from '@/lib/api-client';
import { canBrowseOwnerProfile, hasAllScope, hasPermission, useSession } from '@/session/session';

/** 将站长头像地址解析为可供 Image 组件预览的完整 URL。 */
function resolvePreviewUrl(url: string) {
  const trimmed = url.trim();
  if (!trimmed) return '';
  if (/^https?:\/\//i.test(trimmed)) return trimmed;
  if (trimmed.startsWith('/') && apiBaseUrl) return `${apiBaseUrl}${trimmed}`;
  return '';
}

/** 站长公开资料页面，支持头像上传、基础信息编辑与 412 并发冲突重读。 */
export default function OwnerProfileScreen() {
  const colors = useTheme();
  const isDark = colors.isDark;
  const { state, restore } = useSession();
  const account = state.phase === 'ready' && canBrowseOwnerProfile(state.account) ? state.account : undefined;
  const generation = account?.generation;

  const canUpdate = !!account && hasAllScope(account, 'site:ownerProfile:update');
  const canUpload = !!account && hasPermission(account, 'blog:file:upload');

  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState('');
  const [revision, setRevision] = useState<string | null>(null);

  const [nickname, setNickname] = useState('');
  const [tagline, setTagline] = useState('');
  const [description, setDescription] = useState('');
  const [avatar, setAvatar] = useState('');
  const [website, setWebsite] = useState('');
  const [githubUrl, setGithubUrl] = useState('');
  const [publicEmail, setPublicEmail] = useState('');
  const [location, setLocation] = useState('');

  const [uploadingAvatar, setUploadingAvatar] = useState(false);
  const [avatarViewerOpen, setAvatarViewerOpen] = useState(false);
  const { progress, trackUpload } = useUploadProgress();
  const [saving, setSaving] = useState(false);
  const [formError, setFormError] = useState('');
  const [conflict, setConflict] = useState(false);
  const [notice, setNotice] = useState<{ text: string; tone: ToastTone }>();

  const requestNumber = useRef(0);

  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(() => setNotice(undefined), 3800);
    return () => clearTimeout(timer);
  }, [notice]);

  /** 将站长资料对象回填到表单各输入项。 */
  function fillForm(profile: SiteOwnerProfile | null) {
    setNickname(profile?.nickname ?? '');
    setTagline(profile?.tagline ?? '');
    setDescription(profile?.description ?? '');
    setAvatar(profile?.avatar ?? '');
    setWebsite(profile?.website ?? '');
    setGithubUrl(profile?.githubUrl ?? '');
    setPublicEmail(profile?.publicEmail ?? '');
    setLocation(profile?.location ?? '');
  }

  /** 读取站长公开资料与并发版本号，支持下拉刷新及冲突时保留当前输入。 */
  const load = useCallback(
    async (options?: { pullRefresh?: boolean; keepInputs?: boolean }) => {
      if (!generation) return;
      // 1. 递增请求序号并重置错误状态。
      const attempt = ++requestNumber.current;
      setLoading(true);
      if (options?.pullRefresh) setRefreshing(true);
      setError('');
      setFormError('');
      try {
        // 2. 拉取最新站长资料；保留输入模式下仅更新版本号，否则覆盖表单。
        const result = await readSiteOwnerProfile(generation);
        if (attempt !== requestNumber.current) return;
        setRevision(result.revision);
        if (!options?.keepInputs) {
          fillForm(result.profile);
          setConflict(false);
        } else {
          setConflict(false);
          setNotice({ text: '已同步最新版本，已保留当前编辑内容', tone: 'neutral' });
        }
      } catch (failure) {
        if (attempt !== requestNumber.current) return;
        if (isSessionEnded(failure)) void restore();
        else setError(sessionErrorText(failure, '站长资料加载失败'));
      } finally {
        if (attempt === requestNumber.current) {
          setLoading(false);
          setRefreshing(false);
        }
      }
    },
    [generation, restore],
  );

  useFocusEffect(
    useCallback(() => {
      void load();
      return () => {
        requestNumber.current += 1;
      };
    }, [load]),
  );

  /** 选择本地图片并上传为站长公开头像，回填头像地址输入框。 */
  async function pickAndUploadAvatar() {
    if (!generation || uploadingAvatar || saving) return;
    setFormError('');
    setUploadingAvatar(true);
    try {
      // 1. 调起系统图片选择器，用户取消时直接返回。
      const picked = await pickAdminFile(generation, 'image');
      if (!picked) return;
      // 2. 上传公开展示图并回填头像字段，等待用户保存生效。
      const uploadedUrl = await trackUpload(picked.name, (onProgress) =>
        uploadDisplayImage(generation, picked.uri, 'AVATAR', onProgress),
      );
      setAvatar(uploadedUrl);
      setAvatarViewerOpen(false);
      setNotice({ text: '头像已上传，请点击“保存站长资料”生效', tone: 'success' });
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setFormError(sessionErrorText(failure, '头像上传失败'));
    } finally {
      setUploadingAvatar(false);
    }
  }

  /** 校验并保存站长资料，遇到 412 版本冲突时引导重读最新版本。 */
  async function submitSave() {
    if (!generation || !revision || saving || uploadingAvatar) return;
    // 1. 校验必填的公开昵称长度及可选链接、邮箱格式。
    const trimmedNickname = nickname.trim();
    const trimmedWebsite = website.trim();
    const trimmedGithub = githubUrl.trim();
    const trimmedEmail = publicEmail.trim();
    if (!trimmedNickname || trimmedNickname.length > 64) {
      setFormError('公开昵称不能为空，且不超过 64 字');
      return;
    }
    if (trimmedWebsite && !/^https?:\/\//i.test(trimmedWebsite)) {
      setFormError('个人网站须以 http:// 或 https:// 开头');
      return;
    }
    if (trimmedGithub && !/^https?:\/\//i.test(trimmedGithub)) {
      setFormError('GitHub 地址须以 http:// 或 https:// 开头');
      return;
    }
    if (trimmedEmail && (trimmedEmail.length > 254 || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(trimmedEmail))) {
      setFormError('请输入有效的公开联系邮箱');
      return;
    }
    // 2. 携带版本号提交站长资料更新，并同步最新快照与表单状态。
    setFormError('');
    setSaving(true);
    try {
      const saved = await saveSiteOwnerProfile(generation, revision, {
        nickname: trimmedNickname,
        tagline: tagline.trim(),
        description: description.trim() || null,
        avatar: avatar.trim() || null,
        website: website.trim() || null,
        publicEmail: publicEmail.trim() || null,
        githubUrl: githubUrl.trim() || null,
        location: location.trim() || null,
      });
      setRevision(saved.revision);
      fillForm(saved.profile);
      setConflict(false);
      setNotice({ text: '站长资料已保存', tone: 'success' });
    } catch (failure) {
      // 3. 区分会话失效、412 版本冲突与普通保存错误。
      if (isSessionEnded(failure)) void restore();
      else if (failure instanceof SessionError && (failure.status === 412 || failure.code === 'REVISION_CONFLICT')) {
        setConflict(true);
        setFormError('站长资料已被其他端修改，请读取最新版本后再保存。');
      } else {
        setFormError(sessionErrorText(failure, '保存站长资料失败'));
      }
    } finally {
      setSaving(false);
    }
  }

  if (!account) return null;

  const previewUrl = resolvePreviewUrl(avatar);

  return (
    <>
      <AdminScreen
        title="站长资料"
        leading={
          <PressableScale
            accessibilityRole="button"
            accessibilityLabel="返回"
            onPress={() => (router.canGoBack() ? router.back() : router.replace(DASHBOARD_HREF))}
            style={styles.backBtn}>
            <SymbolView
              name={{ ios: 'chevron.left', android: 'arrow_back' }}
              size={20}
              tintColor={colors.text}
              accessible={false}
            />
          </PressableScale>
        }
        refreshing={refreshing}
        onRefresh={() => void load({ pullRefresh: true })}>

      {loading && !revision ? <ResourceListSkeleton count={2} /> : null}

      {!loading && error ? (
        <ResourceErrorCard message={error} onRetry={() => void load()} />
      ) : null}

      {!error && revision ? (
        <View
          style={[
            styles.card,
            { backgroundColor: colors.surface, borderColor: colors.hairline },
            cardShadow(isDark),
          ]}>
          <View style={styles.avatarRow}>
            <PressableScale
              accessibilityRole="button"
              accessibilityLabel={canUpdate && canUpload ? '查看或更换公开头像' : '查看公开头像'}
              onPress={() => setAvatarViewerOpen(true)}
              style={styles.avatarTouch}>
              {previewUrl ? (
                <Image source={{ uri: previewUrl }} style={[styles.avatarImg, { borderColor: colors.border }]} />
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
              {canUpdate && canUpload && (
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
              <ThemedText type="smallBold" numberOfLines={2}>{nickname.trim() || '公开头像'}</ThemedText>
              {!!tagline.trim() && (
                <ThemedText type="small" themeColor="textMuted" numberOfLines={1}>{tagline.trim()}</ThemedText>
              )}
            </View>
          </View>
          <FileUploadProgress progress={progress} />

          <View style={styles.field}>
            <View style={styles.fieldHeader}>
              <ThemedText type="small" themeColor="textSecondary">公开头像地址</ThemedText>
              <InfoTooltip title="公开头像说明" message="保存资料后，头像将显示在主页、博客侧栏和简历页。" />
            </View>
            <TextInput
              accessibilityLabel="公开头像地址"
              value={avatar}
              onChangeText={setAvatar}
              editable={canUpdate && !saving && !uploadingAvatar}
              maxLength={2048}
              placeholder="输入图片地址"
              placeholderTextColor={colors.textMuted}
              style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
            />
          </View>

          <View style={styles.field}>
            <ThemedText type="small" themeColor="textSecondary">
              公开昵称 *
            </ThemedText>
            <TextInput
              value={nickname}
              onChangeText={setNickname}
              editable={canUpdate && !saving}
              maxLength={64}
              placeholder="请输入公开昵称"
              placeholderTextColor={colors.textMuted}
              style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
            />
          </View>

          <View style={styles.field}>
            <ThemedText type="small" themeColor="textSecondary">
              一句话介绍
            </ThemedText>
            <TextInput
              value={tagline}
              onChangeText={setTagline}
              editable={canUpdate && !saving}
              maxLength={100}
              placeholder="简短标语或签名"
              placeholderTextColor={colors.textMuted}
              style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
            />
          </View>

          <View style={styles.field}>
            <ThemedText type="small" themeColor="textSecondary">
              公开简介
            </ThemedText>
            <TextInput
              value={description}
              onChangeText={setDescription}
              editable={canUpdate && !saving}
              maxLength={500}
              multiline
              placeholder="个人简介"
              placeholderTextColor={colors.textMuted}
              style={[
                styles.input,
                styles.multiline,
                { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background },
              ]}
            />
          </View>

          <View style={styles.field}>
            <ThemedText type="small" themeColor="textSecondary">
              个人网站
            </ThemedText>
            <TextInput
              value={website}
              onChangeText={setWebsite}
              editable={canUpdate && !saving}
              maxLength={2048}
              autoCapitalize="none"
              keyboardType="url"
              placeholder="https://example.com"
              placeholderTextColor={colors.textMuted}
              style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
            />
          </View>

          <View style={styles.field}>
            <ThemedText type="small" themeColor="textSecondary">
              GitHub 主页
            </ThemedText>
            <TextInput
              value={githubUrl}
              onChangeText={setGithubUrl}
              editable={canUpdate && !saving}
              maxLength={2048}
              autoCapitalize="none"
              keyboardType="url"
              placeholder="https://github.com/..."
              placeholderTextColor={colors.textMuted}
              style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
            />
          </View>

          <View style={styles.field}>
            <ThemedText type="small" themeColor="textSecondary">
              自愿公开的联系邮箱
            </ThemedText>
            <TextInput
              value={publicEmail}
              onChangeText={setPublicEmail}
              editable={canUpdate && !saving}
              maxLength={254}
              autoCapitalize="none"
              keyboardType="email-address"
              placeholder="name@example.com"
              placeholderTextColor={colors.textMuted}
              style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
            />
          </View>

          <View style={styles.field}>
            <ThemedText type="small" themeColor="textSecondary">
              所在地
            </ThemedText>
            <TextInput
              value={location}
              onChangeText={setLocation}
              editable={canUpdate && !saving}
              maxLength={100}
              placeholder="城市 / 地区"
              placeholderTextColor={colors.textMuted}
              style={[styles.input, { color: colors.text, borderColor: colors.inputBorder, backgroundColor: colors.background }]}
            />
          </View>

          {formError ? (
            <ThemedText type="small" style={{ color: colors.danger }}>
              {formError}
            </ThemedText>
          ) : null}

          {conflict ? (
            <View style={styles.conflictActions}>
              <ActionButton
                label="读取最新并保留输入"
                variant="secondary"
                onPress={() => void load({ keepInputs: true })}
                disabled={saving}
              />
              <ActionButton
                label="放弃修改并重置"
                variant="ghost"
                onPress={() => void load({ keepInputs: false })}
                disabled={saving}
              />
            </View>
          ) : null}

          {canUpdate ? (
            <ActionButton
              label={saving ? '保存中…' : '保存站长资料'}
              onPress={() => void submitSave()}
              disabled={saving || uploadingAvatar || !revision}
            />
          ) : (
            <ThemedText type="small" themeColor="textMuted">
              当前账号仅具查看权限，无法修改站长资料。
            </ThemedText>
          )}
        </View>
      ) : null}
      </AdminScreen>
      <ImagePreviewModal
        visible={avatarViewerOpen}
        uri={previewUrl || undefined}
        filename="site_owner_avatar"
        canUpload={canUpdate && canUpload}
        uploading={uploadingAvatar}
        onUpload={() => void pickAndUploadAvatar()}
        onSaved={(message) => setNotice({ text: message, tone: 'success' })}
        onError={(message) => setNotice({ text: message, tone: 'error' })}
        onClose={() => setAvatarViewerOpen(false)}
      />
      <ToastPill message={notice?.text} tone={notice?.tone} />
    </>
  );
}

const styles = StyleSheet.create({
  backBtn: {
    width: 40,
    height: 40,
    alignItems: 'center',
    justifyContent: 'center',
    borderRadius: Radii.control,
  },
  card: {
    borderRadius: Radii.card,
    borderWidth: 1,
    padding: 16,
    gap: 16,
  },
  avatarRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
  },
  avatarTouch: {
    position: 'relative',
  },
  avatarImg: {
    width: 64,
    height: 64,
    borderRadius: 32,
    borderWidth: 1,
  },
  avatarPlaceholder: {
    width: 64,
    height: 64,
    borderRadius: 32,
    alignItems: 'center',
    justifyContent: 'center',
  },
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
  avatarMeta: {
    flex: 1,
    gap: 4,
  },
  fieldHeader: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 4,
  },
  field: {
    gap: 8,
  },
  input: {
    borderWidth: 1,
    borderRadius: Radii.control,
    paddingHorizontal: 12,
    paddingVertical: 10,
    fontSize: 15,
  },
  multiline: {
    minHeight: 88,
    textAlignVertical: 'top',
  },
  conflictActions: {
    gap: 8,
  },
});
