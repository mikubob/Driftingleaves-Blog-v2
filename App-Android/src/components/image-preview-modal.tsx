import { Image } from 'expo-image';
import { SymbolView, type SymbolViewProps } from 'expo-symbols';
import { useState, type ReactNode } from 'react';
import { ActivityIndicator, Modal, Platform, StyleSheet, useWindowDimensions, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { saveImageToGallery } from '@/api/file';
import { PressableScale } from '@/components/pressable-scale';
import { ThemedText } from '@/components/themed-text';
import { Radii } from '@/constants/theme';

const appearances = {
  avatar: { subject: '头像', label: '头像', icon: { ios: 'person.crop.circle', android: 'person', web: 'person' }, tint: '#bbb4d8', background: '#292538' },
  article: { subject: '封面', label: '文章封面', icon: { ios: 'photo', android: 'image', web: 'image' }, tint: '#a2c8ef', background: '#1d334a' },
  music: { subject: '封面', label: '音乐封面', icon: { ios: 'music.note', android: 'music_note', web: 'music_note' }, tint: '#d5b0f1', background: '#39244a' },
  link: { subject: '头像', label: '友链头像', icon: { ios: 'link', android: 'link', web: 'link' }, tint: '#a7dbc4', background: '#203b32' },
  experience: { subject: 'Logo', label: '经历 Logo', icon: { ios: 'briefcase', android: 'work', web: 'work' }, tint: '#ecc698', background: '#483322' },
  skill: { subject: '图标', label: '技能图标', icon: { ios: 'bolt', android: 'bolt', web: 'bolt' }, tint: '#f0d388', background: '#403619' },
  social: { subject: '图标', label: '社交图标', icon: { ios: 'bubble.left', android: 'chat', web: 'chat' }, tint: '#a6d8e1', background: '#20383e' },
} satisfies Record<string, { subject: string; label: string; icon: SymbolViewProps['name']; tint: string; background: string }>;

export type ImagePreviewKind = keyof typeof appearances;

const previewText = '#e5e5e5';

/** 图片加载中或没有可显示的图片时，按预览类型保留占位。 */
export function ImagePreviewPlaceholder({ kind, size, loading }: {
  kind: ImagePreviewKind;
  size: number;
  loading?: boolean;
}) {
  const { icon, tint } = appearances[kind];
  return loading
    ? <ActivityIndicator color={tint} />
    : <SymbolView name={icon} size={size} tintColor={tint} accessible={false} style={{ width: size, height: size }} />;
}

export const imagePreviewAppearances = appearances;

type ImagePreviewModalProps = {
  visible: boolean;
  uri?: string;
  kind?: ImagePreviewKind;
  generation?: string;
  filename?: string;
  canUpload?: boolean;
  uploading?: boolean;
  uploadDisabled?: boolean;
  uploadLabel?: string;
  busyLabel?: string;
  loading?: boolean;
  failed?: boolean;
  feedback?: ReactNode;
  onImageError?: () => void;
  onUpload?: () => void;
  onSaved?: (message: string) => void;
  onError?: (message: string) => void;
  onClose: () => void;
};

/**
 * 全屏图片预览
 * 根据可用操作提供保存到相册和上传替换入口。
 */
export function ImagePreviewModal({
  visible,
  uri,
  kind = 'avatar',
  generation,
  filename,
  canUpload = false,
  uploading = false,
  uploadDisabled = false,
  uploadLabel,
  busyLabel = '上传中…',
  loading,
  failed,
  feedback,
  onImageError,
  onUpload,
  onSaved,
  onError,
  onClose,
}: ImagePreviewModalProps) {
  const insets = useSafeAreaInsets();
  const { width, height, fontScale } = useWindowDimensions();
  const [saving, setSaving] = useState(false);
  const [saveFeedback, setSaveFeedback] = useState('');
  const { label, subject, background } = appearances[kind];
  const saveLabel = `保存${subject}`;
  const chooseLabel = uploadLabel ?? `${uri || failed ? '更换' : '上传'}${subject}`;
  const previewUri = failed ? undefined : uri;

  const previewSize = Math.min(width, Math.round(height * 0.62));
  const iconBox = Platform.OS === 'ios' ? 20 : Math.ceil(20 * Math.max(1, fontScale));
  const closeBox = Platform.OS === 'ios' ? 22 : Math.ceil(22 * Math.max(1, fontScale));

  /** 保存当前图片并在预览内显示结果。 */
  async function handleSave() {
    if (!previewUri || saving || uploading) return;
    setSaveFeedback('');
    setSaving(true);
    try {
      const result = await saveImageToGallery(previewUri, filename, generation);
      if (result.saved) {
        const message = `${subject}已保存到相册`;
        setSaveFeedback(message);
        onSaved?.(message);
      } else {
        const message = result.message || `${saveLabel}失败`;
        setSaveFeedback(message);
        onError?.(message);
      }
    } catch {
      const message = `${saveLabel}失败`;
      setSaveFeedback(message);
      onError?.(message);
    } finally {
      setSaving(false);
    }
  }

  function close() {
    setSaveFeedback('');
    onClose();
  }

  return (
    <Modal
      visible={visible}
      animationType="fade"
      statusBarTranslucent
      presentationStyle="fullScreen"
      onRequestClose={close}>
      <View style={styles.root}>
        <View style={[styles.topBar, { paddingTop: insets.top + 8 }]}>
          <PressableScale
            accessibilityRole="button"
            accessibilityLabel={`关闭${label}预览`}
            hitSlop={8}
            onPress={close}
            style={styles.closeBtn}>
            <SymbolView
              name={{ ios: 'xmark', android: 'close', web: 'close' }}
              size={22}
              tintColor={previewText}
              accessible={false}
              style={{ width: closeBox, height: closeBox }}
            />
          </PressableScale>
        </View>

        <View style={styles.stage}>
          {previewUri ? (
            <Image
              source={previewUri}
              style={{ width: previewSize, height: previewSize }}
              contentFit="contain"
              accessibilityLabel={`${label}大图`}
              onError={onImageError}
            />
          ) : (
            <View style={styles.placeholder}>
              <View style={[styles.placeholderArt, { backgroundColor: background },
                kind === 'avatar' && styles.avatarArt, kind === 'article' && styles.articleArt]}>
                <ImagePreviewPlaceholder kind={kind} size={48} loading={loading} />
              </View>
              <ThemedText type="small" style={styles.placeholderText}>
                {loading ? '正在读取图片…' : failed ? '图片加载失败' : `暂未设置${label}`}
              </ThemedText>
            </View>
          )}
        </View>

        <View style={[styles.bottomBar, { paddingBottom: Math.max(insets.bottom, 16) + 16 }]}>
          {feedback}
          {!!saveFeedback && (
            <ThemedText type="small" accessibilityLiveRegion="polite" style={styles.feedback}>
              {saveFeedback}
            </ThemedText>
          )}
          <View style={styles.actionRow}>
            {previewUri ? (
              <PressableScale
                accessibilityRole="button"
                accessibilityLabel={saveLabel}
                disabled={saving || uploading}
                onPress={() => void handleSave()}
                style={styles.actionCard}>
                {saving ? (
                  <ActivityIndicator size="small" color={previewText} />
                ) : (
                  <SymbolView
                    name={{ ios: 'arrow.down.circle', android: 'download', web: 'download' }}
                    size={20}
                    tintColor={previewText}
                    accessible={false}
                    style={{ width: iconBox, height: iconBox }}
                  />
                )}
                <ThemedText type="smallBold" style={styles.actionText}>
                  {saving ? '保存中…' : saveLabel}
                </ThemedText>
              </PressableScale>
            ) : null}

            {canUpload && onUpload ? (
              <PressableScale
                accessibilityRole="button"
                accessibilityLabel={chooseLabel}
                disabled={uploading || saving || uploadDisabled}
                onPress={() => {
                  setSaveFeedback('');
                  onUpload();
                }}
                style={styles.actionCard}>
                {uploading ? (
                  <ActivityIndicator size="small" color={previewText} />
                ) : (
                  <SymbolView
                    name={{ ios: 'photo.on.rectangle', android: 'image', web: 'image' }}
                    size={20}
                    tintColor={previewText}
                    accessible={false}
                    style={{ width: iconBox, height: iconBox }}
                  />
                )}
                <ThemedText type="smallBold" style={styles.actionText}>
                  {uploading ? busyLabel : chooseLabel}
                </ThemedText>
              </PressableScale>
            ) : null}
          </View>
        </View>
      </View>
    </Modal>
  );
}

const styles = StyleSheet.create({
  root: {
    flex: 1,
    backgroundColor: '#000000',
  },
  topBar: {
    paddingHorizontal: 12,
    flexDirection: 'row',
    alignItems: 'center',
  },
  closeBtn: {
    width: 44,
    height: 44,
    borderRadius: 22,
    alignItems: 'center',
    justifyContent: 'center',
  },
  stage: {
    flex: 1,
    alignItems: 'center',
    justifyContent: 'center',
  },
  placeholder: {
    alignItems: 'center',
    justifyContent: 'center',
    gap: 12,
  },
  placeholderArt: {
    width: 112,
    height: 112,
    borderRadius: Radii.card,
    alignItems: 'center',
    justifyContent: 'center',
  },
  avatarArt: { borderRadius: 56 },
  articleArt: { width: 180, height: 101 },
  placeholderText: {
    color: 'rgba(255,255,255,0.6)',
  },
  bottomBar: {
    paddingHorizontal: 16,
    paddingTop: 16,
    gap: 12,
  },
  feedback: { color: previewText, textAlign: 'center' },
  actionRow: {
    flexDirection: 'row',
    gap: 12,
  },
  actionCard: {
    flex: 1,
    minHeight: 48,
    borderRadius: Radii.control,
    backgroundColor: '#1c1c1e',
    borderWidth: StyleSheet.hairlineWidth,
    borderColor: 'rgba(255,255,255,0.12)',
    paddingHorizontal: 16,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 8,
  },
  actionText: {
    color: previewText,
  },
});
