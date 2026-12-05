import { Image } from 'expo-image';
import { useEffect, useState } from 'react';
import { ActivityIndicator, Pressable, StyleSheet, View } from 'react-native';

import { readArticleImage } from '@/api/article';
import { ThemedText } from '@/components/themed-text';
import { Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';

type Props = {
  body: string;
  articleId?: string;
  generation: string;
  localImages: Record<string, string>;
  onError: (error: unknown) => void;
};

function parseLines(body: string) {
  const parsed: { index: number; line: string; inCode: boolean }[] = [];
  let inCode = false;
  const rawLines = body.split(/\r?\n/);
  for (let index = 0; index < rawLines.length; index++) {
    const line = rawLines[index];
    if (/^\s*(```|~~~)/.test(line)) {
      inCode = !inCode;
      continue;
    }
    parsed.push({ index, line, inCode });
  }
  return parsed;
}

/** 轻量安全 Markdown 预览：纯原生文本排版，不执行任何主动脚本内容。 */
export function ArticlePreview({ body, articleId, generation, localImages, onError }: Props) {
  const colors = useTheme();
  const parsedLines = parseLines(body);

  return parsedLines.map(({ index, line, inCode }) => {
    if (inCode) {
      return (
        <View key={index} style={[styles.codeLine, { backgroundColor: colors.backgroundElement }]}>
          <ThemedText selectable type="code">
            {line || ' '}
          </ThemedText>
        </View>
      );
    }

    const headingMatch = /^(#{1,6})\s+(.*)$/.exec(line);
    const quoteMatch = !headingMatch ? /^>\s?(.*)$/.exec(line) : null;
    const table = !headingMatch && !quoteMatch && line.trimStart().startsWith('|');
    const text = headingMatch ? headingMatch[2] : quoteMatch ? quoteMatch[1] : line;
    const headingLevel = headingMatch ? headingMatch[1].length : 0;

    if (quoteMatch) {
      return (
        <View
          key={index}
          style={[
            styles.quote,
            { backgroundColor: colors.backgroundElement, borderLeftColor: colors.border },
          ]}>
          <ThemedText selectable type="small" themeColor="textSecondary">
            {text || ' '}
          </ThemedText>
        </View>
      );
    }

    const pieces = text.split(/(!\[[^\]]*\]\([^)]*\))/g);
    return pieces.map((piece, part) => {
      if (!piece && pieces.length > 1) return null;
      const key = `${index}:${part}`;
      const image = /^!\[([^\]]*)\]\(([^)]*)\)$/.exec(piece);
      if (!image) {
        return (
          <ThemedText
            key={key}
            selectable
            type={table ? 'code' : 'default'}
            style={
              headingLevel === 1
                ? styles.h1
                : headingLevel === 2
                  ? styles.h2
                  : headingLevel >= 3
                    ? styles.h3
                    : styles.paragraph
            }>
            {piece || ' '}
          </ThemedText>
        );
      }
      const [, alt, target] = image;
      // 只从本站的当前文章附件路由请求私有图片。
      const attachment = /^\/api\/v1\/blog\/articles\/([1-9]\d{0,18})\/files\/([1-9]\d{0,18})\/content$/.exec(target);
      const label = alt || '文章图片';
      if (!attachment || !articleId || attachment[1] !== articleId) {
        return (
          <View key={key} style={[styles.imageFallback, { backgroundColor: colors.backgroundElement, borderColor: colors.border }]}>
            <ThemedText type="small" themeColor="textSecondary">
              ［图片 {label}］
            </ThemedText>
          </View>
        );
      }
      return (
        <PreviewImage
          key={`${key}:${attachment[2]}`}
          label={label}
          generation={generation}
          articleId={articleId}
          fileId={attachment[2]}
          localUri={localImages[target]}
          onError={onError}
        />
      );
    });
  });
}

function PreviewImage({
  label,
  generation,
  articleId,
  fileId,
  localUri,
  onError,
}: {
  label: string;
  generation: string;
  articleId: string;
  fileId: string;
  localUri?: string;
  onError: Props['onError'];
}) {
  const colors = useTheme();
  const [loadedUri, setLoadedUri] = useState<string>();
  const [failed, setFailed] = useState(false);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    if (localUri) return;
    let active = true;
    void readArticleImage(generation, articleId, fileId).then(
      (uri) => {
        if (active) setLoadedUri(uri);
      },
      (error) => {
        if (!active) return;
        onError(error);
        setFailed(true);
      },
    );
    return () => {
      active = false;
    };
  }, [articleId, attempt, fileId, generation, localUri, onError]);

  if (failed) {
    return (
      <Pressable
        accessibilityRole="button"
        style={[styles.retry, { backgroundColor: colors.backgroundElement, borderColor: colors.border }]}
        onPress={() => {
          setFailed(false);
          setLoadedUri(undefined);
          setAttempt(attempt + 1);
        }}>
        <ThemedText type="small" themeColor="textSecondary">
          图片预览失败，重试
        </ThemedText>
      </Pressable>
    );
  }
  const uri = localUri ?? loadedUri;
  if (!uri) {
    return (
      <View style={[styles.imageLoading, { backgroundColor: colors.backgroundElement }]}>
        <ActivityIndicator accessibilityLabel="正在加载图片" color={colors.textSecondary} />
      </View>
    );
  }
  return (
    <Image
      accessible
      accessibilityLabel={label}
      source={uri}
      cachePolicy="none"
      contentFit="contain"
      onError={() => setFailed(true)}
      style={[styles.image, { backgroundColor: colors.backgroundElement }]}
    />
  );
}

const styles = StyleSheet.create({
  h1: {
    fontSize: 21,
    lineHeight: 29,
    fontWeight: '700',
    letterSpacing: -0.3,
    marginTop: 10,
  },
  h2: {
    fontSize: 18,
    lineHeight: 26,
    fontWeight: '700',
    letterSpacing: -0.2,
    marginTop: 8,
  },
  h3: {
    fontSize: 16,
    lineHeight: 24,
    fontWeight: '600',
    marginTop: 6,
  },
  paragraph: {
    fontSize: 15,
    lineHeight: 25,
  },
  codeLine: {
    paddingHorizontal: 10,
    paddingVertical: 3,
    borderRadius: 6,
  },
  quote: {
    borderLeftWidth: 3,
    paddingHorizontal: 12,
    paddingVertical: 8,
    borderTopRightRadius: Radii.inner,
    borderBottomRightRadius: Radii.inner,
  },
  image: {
    width: '100%',
    height: 210,
    marginVertical: 6,
    borderRadius: Radii.control,
  },
  imageLoading: {
    width: '100%',
    height: 140,
    marginVertical: 6,
    borderRadius: Radii.control,
    alignItems: 'center',
    justifyContent: 'center',
  },
  imageFallback: {
    padding: 14,
    marginVertical: 6,
    borderRadius: Radii.control,
    borderWidth: 1,
    borderStyle: 'dashed',
    alignItems: 'center',
  },
  retry: {
    minHeight: 48,
    paddingHorizontal: 14,
    borderRadius: Radii.control,
    borderWidth: 1,
    alignItems: 'center',
    justifyContent: 'center',
  },
});
