import { Image } from 'expo-image';
import { SymbolView } from 'expo-symbols';
import { useState } from 'react';
import { ActivityIndicator, Modal, Platform, StyleSheet, useWindowDimensions, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { saveImageToGallery } from '@/api/file';
import { PressableScale } from '@/components/pressable-scale';
import { ThemedText } from '@/components/themed-text';
import { Radii } from '@/constants/theme';

type AvatarPreviewModalProps = {
  visible: boolean;
  uri?: string;
  filename?: string;
  canUpload?: boolean;
  uploading?: boolean;
  onUpload?: () => void;
  onSaved?: (message: string) => void;
  onError?: (message: string) => void;
  onClose: () => void;
};

/** 全屏黑色背景头像预览弹窗：支持查看大图、保存头像到相册及更换头像。 */
export function AvatarPreviewModal({
  visible,
  uri,
  filename,
  canUpload = false,
  uploading = false,
  onUpload,
  onSaved,
  onError,
  onClose,
}: AvatarPreviewModalProps) {
  const insets = useSafeAreaInsets();
  const { width, height, fontScale } = useWindowDimensions();
  const [saving, setSaving] = useState(false);

  const previewSize = Math.min(width, Math.round(height * 0.62));
  const iconBox = Platform.OS === 'ios' ? 20 : Math.ceil(20 * Math.max(1, fontScale));
  const closeBox = Platform.OS === 'ios' ? 22 : Math.ceil(22 * Math.max(1, fontScale));

  /** 将当前头像下载保存到手机相册并回调结果提示。 */
  async function handleSave() {
    if (!uri || saving || uploading) return;
    setSaving(true);
    try {
      const result = await saveImageToGallery(uri, filename);
      if (result.saved) {
        onSaved?.(result.message || '头像已保存到相册');
      } else {
        onError?.(result.message || '保存头像失败');
      }
    } catch {
      onError?.('保存头像失败');
    } finally {
      setSaving(false);
    }
  }

  return (
    <Modal
      visible={visible}
      animationType="fade"
      statusBarTranslucent
      presentationStyle="fullScreen"
      onRequestClose={onClose}>
      <View style={styles.root}>
        <View style={[styles.topBar, { paddingTop: insets.top + 8 }]}>
          <PressableScale
            accessibilityRole="button"
            accessibilityLabel="关闭头像预览"
            hitSlop={8}
            onPress={onClose}
            style={styles.closeBtn}>
            <SymbolView
              name={{ ios: 'xmark', android: 'close', web: 'close' }}
              size={22}
              tintColor="#ffffff"
              accessible={false}
              style={{ width: closeBox, height: closeBox }}
            />
          </PressableScale>
        </View>

        <View style={styles.stage}>
          {uri ? (
            <Image
              source={{ uri }}
              style={{ width: previewSize, height: previewSize }}
              contentFit="contain"
              accessibilityLabel="头像大图"
            />
          ) : (
            <View style={styles.placeholder}>
              <SymbolView
                name={{ ios: 'person.crop.circle', android: 'person', web: 'person' }}
                size={56}
                tintColor="rgba(255,255,255,0.45)"
                accessible={false}
              />
              <ThemedText type="small" style={styles.placeholderText}>
                暂未设置头像
              </ThemedText>
            </View>
          )}
        </View>

        <View style={[styles.bottomBar, { paddingBottom: Math.max(insets.bottom, 16) + 16 }]}>
          <View style={styles.actionRow}>
            {uri ? (
              <PressableScale
                accessibilityRole="button"
                accessibilityLabel="保存头像"
                disabled={saving || uploading}
                onPress={() => void handleSave()}
                style={styles.actionCard}>
                {saving ? (
                  <ActivityIndicator size="small" color="#ffffff" />
                ) : (
                  <SymbolView
                    name={{ ios: 'arrow.down.circle', android: 'download', web: 'download' }}
                    size={20}
                    tintColor="#ffffff"
                    accessible={false}
                    style={{ width: iconBox, height: iconBox }}
                  />
                )}
                <ThemedText type="smallBold" style={styles.actionText}>
                  {saving ? '保存中…' : '保存头像'}
                </ThemedText>
              </PressableScale>
            ) : null}

            {canUpload && onUpload ? (
              <PressableScale
                accessibilityRole="button"
                accessibilityLabel="更换头像"
                disabled={uploading || saving}
                onPress={onUpload}
                style={styles.actionCard}>
                {uploading ? (
                  <ActivityIndicator size="small" color="#ffffff" />
                ) : (
                  <SymbolView
                    name={{ ios: 'photo.on.rectangle', android: 'image', web: 'image' }}
                    size={20}
                    tintColor="#ffffff"
                    accessible={false}
                    style={{ width: iconBox, height: iconBox }}
                  />
                )}
                <ThemedText type="smallBold" style={styles.actionText}>
                  {uploading ? '上传中…' : '更换头像'}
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
  placeholderText: {
    color: 'rgba(255,255,255,0.6)',
  },
  bottomBar: {
    paddingHorizontal: 16,
    paddingTop: 16,
  },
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
    color: '#ffffff',
  },
});
