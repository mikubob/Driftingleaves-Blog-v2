import { useState } from 'react';
import { StyleSheet, TextInput, View } from 'react-native';

import type { ArticleFields } from '@/api/article';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ThemedText } from '@/components/themed-text';
import { Fonts, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';

import { ArticleSheet } from './article-sheet';

const fieldLabels: Record<keyof ArticleFields, string> = {
  title: '标题',
  markdownContent: '正文',
  slug: 'Slug',
  summary: '摘要',
  categoryId: '分类 ID',
  coverUrl: '封面链接',
  articleType: '来源类型',
  originalUrl: '原文链接',
  visibility: '可见范围',
  isTop: '置顶',
  allowComment: '允许评论',
  tagIds: '标签 ID',
};

function sameValue(left: ArticleFields[keyof ArticleFields], right: ArticleFields[keyof ArticleFields]) {
  if (Array.isArray(left) && Array.isArray(right)) return left.join(',') === right.join(',');
  return left === right;
}

function fieldText(field: keyof ArticleFields, value: ArticleFields[keyof ArticleFields]) {
  if (field === 'visibility') return value === 1 ? '公开' : '私密';
  if (field === 'articleType' && typeof value === 'number') return ['原创', '转载', '翻译'][value - 1];
  if (field === 'isTop' || field === 'allowComment') return value === 1 ? '是' : '否';
  return String(value ?? '') || '（空）';
}

export function ArticleConflict({
  base,
  local,
  latest,
  online,
  banner,
  close,
  confirm,
}: {
  base: ArticleFields;
  local: ArticleFields;
  latest: ArticleFields;
  online: boolean;
  banner?: string;
  close: () => void;
  confirm: (fields: ArticleFields) => void;
}) {
  const colors = useTheme();
  const keys = Object.keys(fieldLabels) as (keyof ArticleFields)[];
  const differing = keys.filter((key) => !sameValue(local[key], latest[key]));
  const [merged, setMerged] = useState(() => {
    const next = { ...latest };
    for (const key of keys) {
      if (!sameValue(local[key], base[key])) Object.assign(next, { [key]: local[key] });
    }
    return next;
  });

  function choose(key: keyof ArticleFields, source: ArticleFields) {
    setMerged((current) => ({ ...current, [key]: source[key] }));
  }

  function compareField(key: keyof ArticleFields) {
    return (
      <View
        key={key}
        style={[styles.diffBox, { backgroundColor: colors.surface, borderColor: colors.hairline }]}>
        <ThemedText type="smallBold">{fieldLabels[key]}</ThemedText>
        <View style={[styles.diffItem, { backgroundColor: colors.background }]}>
          <ThemedText type="small" selectable>
            手机输入 · {fieldText(key, local[key])}
          </ThemedText>
        </View>
        <View style={[styles.diffItem, { backgroundColor: colors.background }]}>
          <ThemedText type="small" selectable>
            服务器最新 · {fieldText(key, latest[key])}
          </ThemedText>
        </View>
        <View style={styles.choices}>
          {(
            [
              [local, '采用手机输入'],
              [latest, '采用服务器内容'],
            ] as const
          ).map(([source, label]) => {
            const selected = sameValue(merged[key], source[key]);
            return (
              <PressableScale
                key={label}
                accessibilityRole="button"
                accessibilityLabel={`${fieldLabels[key]} ${label}`}
                accessibilityState={{ selected }}
                pressedScale={0.95}
                reboundScale={1.02}
                onPress={() => choose(key, source)}
                style={[
                  styles.choice,
                  {
                    backgroundColor: selected ? colors.action : colors.backgroundElement,
                    borderColor: selected ? colors.action : colors.border,
                  },
                ]}>
                <ThemedText
                  style={[
                    styles.choiceText,
                    { color: selected ? colors.actionText : colors.text },
                  ]}>
                  {label}
                </ThemedText>
              </PressableScale>
            );
          })}
        </View>
        {key === 'markdownContent' && (
          <TextInput
            accessibilityLabel="合并后的正文"
            multiline
            value={merged.markdownContent}
            onChangeText={(markdownContent) => setMerged((current) => ({ ...current, markdownContent }))}
            style={[
              styles.body,
              {
                color: colors.text,
                backgroundColor: colors.background,
                borderColor: colors.border,
              },
            ]}
          />
        )}
      </View>
    );
  }

  const settings = differing.filter((key) => key !== 'title' && key !== 'markdownContent');
  return (
    <ArticleSheet title="文章版本冲突" close={close}>
      {banner && (
        <View
          style={[
            styles.warnBox,
            { backgroundColor: colors.commentSoft, borderColor: colors.commentBorder },
          ]}>
          <ThemedText accessibilityRole="alert" type="small" themeColor="comment">
            {banner}
          </ThemedText>
        </View>
      )}
      <ThemedText type="small" themeColor="textSecondary">
        请核对两端的修改并确认合并结果。
      </ThemedText>
      {online && (
        <View
          style={[
            styles.warnBox,
            { backgroundColor: colors.dangerSoft, borderColor: colors.dangerBorder },
          ]}>
          <ThemedText type="small" themeColor="danger">
            保存后会立即更新线上内容。
          </ThemedText>
        </View>
      )}
      {differing.includes('title') && compareField('title')}
      {differing.includes('markdownContent') && compareField('markdownContent')}
      {settings.length > 0 && (
        <ThemedText type="smallBold" themeColor="textSecondary">
          文章设置
        </ThemedText>
      )}
      {settings.map(compareField)}
      <ActionButton label="确认合并并保存" onPress={() => confirm(merged)} />
    </ArticleSheet>
  );
}

const styles = StyleSheet.create({
  warnBox: {
    borderRadius: Radii.control,
    borderWidth: 1,
    padding: 12,
  },
  diffBox: {
    borderRadius: Radii.control + 2,
    borderWidth: 1,
    padding: 13,
    gap: 9,
  },
  diffItem: {
    borderRadius: Radii.inner,
    paddingHorizontal: 11,
    paddingVertical: 9,
  },
  choices: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    gap: 8,
  },
  choice: {
    minHeight: 48,
    paddingHorizontal: 13,
    borderRadius: Radii.inner,
    borderWidth: 1,
    alignItems: 'center',
    justifyContent: 'center',
  },
  choiceText: {
    fontSize: 13,
    fontWeight: '600',
  },
  body: {
    borderWidth: 1,
    minHeight: 110,
    borderRadius: Radii.inner,
    padding: 10,
    fontFamily: Fonts.mono,
    fontSize: 13,
    lineHeight: 20,
    textAlignVertical: 'top',
  },
});
