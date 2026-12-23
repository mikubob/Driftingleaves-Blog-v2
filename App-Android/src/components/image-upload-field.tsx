import { Image } from 'expo-image';
import { useState } from 'react';
import { Keyboard, StyleSheet } from 'react-native';

import { FileUploadProgress } from '@/components/file-upload-progress';
import {
  imagePreviewAppearances,
  type ImagePreviewKind,
  ImagePreviewModal,
  ImagePreviewPlaceholder,
} from '@/components/image-preview-modal';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ThemedText } from '@/components/themed-text';
import { Radii } from '@/constants/theme';
import type { UploadProgress } from '@/hooks/use-upload-progress';

type Props = {
  kind: Exclude<ImagePreviewKind, 'avatar'>;
  uri?: string;
  generation?: string;
  loading?: boolean;
  failed?: boolean;
  uploading?: boolean;
  uploadDisabled?: boolean;
  uploadLabel?: string;
  busyLabel?: string;
  progress?: UploadProgress | null;
  notice?: string;
  onUpload?: () => void;
  onRetry?: () => void;
};

/**
 * 表单图片字段
 * 展示当前缩略图，点击后进入全屏预览或更换图片。
 */
export function ImageUploadField({
  kind, uri, generation, loading, failed, uploading, uploadDisabled, uploadLabel,
  busyLabel, progress, notice, onUpload, onRetry,
}: Props) {
  const [open, setOpen] = useState(false);
  const [failedUri, setFailedUri] = useState<string>();
  const { label, background } = imagePreviewAppearances[kind];
  const previewFailed = failed || (!!uri && failedUri === uri);
  const aspectStyle = kind === 'article' ? styles.article : kind === 'music' ? styles.music : styles.small;

  return (
    <>
      <PressableScale
        accessibilityRole="button"
        accessibilityLabel={`${label}预览${previewFailed ? '，图片加载失败' : ''}`}
        onPress={() => {
          Keyboard.dismiss();
          setFailedUri(undefined);
          setOpen(true);
        }}
        style={[styles.preview, aspectStyle, { backgroundColor: background }]}>
        {uri && !previewFailed ? (
          <Image
            key={uri}
            source={uri}
            contentFit={kind === 'article' || kind === 'music' ? 'cover' : 'contain'}
            style={StyleSheet.absoluteFill}
            accessible={false}
            onError={() => setFailedUri(uri)}
          />
        ) : (
          <ImagePreviewPlaceholder kind={kind} size={kind === 'article' ? 42 : 32} loading={loading} />
        )}
      </PressableScale>
      {open && (
        <ImagePreviewModal
          visible
          kind={kind}
          uri={uri}
          generation={generation}
          loading={loading}
          failed={previewFailed}
          canUpload={!!onUpload}
          uploading={uploading}
          uploadDisabled={uploadDisabled}
          uploadLabel={uploadLabel}
          busyLabel={busyLabel}
          onImageError={() => setFailedUri(uri)}
          onUpload={onUpload}
          onClose={() => setOpen(false)}
          feedback={
            <>
              <FileUploadProgress progress={progress ?? null} onDark />
              {!!notice && (
                <ThemedText type="small" accessibilityLiveRegion="polite" style={styles.notice}>{notice}</ThemedText>
              )}
              {onRetry && <ActionButton label="重试上传" variant="secondary" onPress={onRetry} />}
            </>
          }
        />
      )}
    </>
  );
}

const styles = StyleSheet.create({
  preview: {
    borderRadius: Radii.control,
    overflow: 'hidden',
    alignItems: 'center',
    justifyContent: 'center',
  },
  article: { width: '100%', aspectRatio: 16 / 9 },
  music: { width: 112, height: 112, alignSelf: 'flex-start' },
  small: { width: 72, height: 72, alignSelf: 'flex-start' },
  notice: { color: '#ffffff', textAlign: 'center' },
});
