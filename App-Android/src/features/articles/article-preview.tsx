import { requireNativeModule, requireNativeView } from 'expo';
import type { ViewProps } from 'react-native';

import { Colors } from '@/constants/theme';
import { apiBaseUrl } from '@/lib/api-client';

type Props = ViewProps & {
  title?: string;
  body: string;
  articleId?: string;
  generation: string;
  localImages?: Record<string, string>;
  dark: boolean;
  onSessionError: () => void;
};

type BodySelection = {
  body: string;
  start: number;
  end: number;
  composing: boolean;
};

const PreviewView = requireNativeView<ViewProps & {
  snapshot: string;
  onSessionError: () => void;
}>('ArticlePreview');

/** 通过原生模块读取正文输入框当前文本、选区范围与输入法组合状态。 */
export function readBodySelection(tag: number) {
  return requireNativeModule<{
    bodySelection: (tag: number) => Promise<BodySelection | null>;
  }>('ArticlePreview').bodySelection(tag);
}

/**
 * 文章离线预览
 * 将正文交给安装包内的预览视图，由原生层读取本机图片和受保护的附件。
 */
export function ArticlePreview({ style, onSessionError, ...article }: Props) {
  return (
    <PreviewView
      style={[style, { backgroundColor: article.dark ? Colors.dark.surface : Colors.light.surface }]}
      snapshot={JSON.stringify({ ...article, site: apiBaseUrl })}
      onSessionError={onSessionError}
    />
  );
}
