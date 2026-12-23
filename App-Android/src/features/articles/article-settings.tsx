import { useEffect, useState } from 'react';
import { StyleSheet, TextInput, View } from 'react-native';

import { readArticleOptions, type ArticleCategory, type ArticleFields, type ArticleTag } from '@/api/article';
import { ElasticSwitch } from '@/components/elastic-switch';
import { FileUploadProgress } from '@/components/file-upload-progress';
import { ImageUploadField } from '@/components/image-upload-field';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ThemedText } from '@/components/themed-text';
import { Radii } from '@/constants/theme';
import { useCoverPreview } from '@/hooks/use-cover-preview';
import { useTheme } from '@/hooks/use-theme';
import type { UploadProgress } from '@/hooks/use-upload-progress';

import { ArticleSheet } from './article-sheet';

type Props = {
  generation: string;
  fields: ArticleFields;
  category: ArticleCategory | null;
  tags: ArticleTag[];
  editable: boolean;
  queryCategories: boolean;
  queryTags: boolean;
  localImages: Record<string, string>;
  uploadProgress: UploadProgress | null;
  coverUpload?: {
    saving: boolean;
    uploading: boolean;
    label?: string;
    disabled: boolean;
    onPress: () => Promise<void>;
    retry?: () => void;
    notice?: { text: string; error?: boolean };
  };
  onError: (error: unknown) => void;
  update: (fields: Partial<ArticleFields>) => void;
  close: () => void;
};

/**
 * 文章设置
 * 编辑摘要、封面与发布选项，按查询权限加载分类和标签。
 */
export function ArticleSettings({
  generation,
  fields,
  category,
  tags,
  editable,
  queryCategories,
  queryTags,
  localImages,
  uploadProgress,
  coverUpload,
  onError,
  update,
  close,
}: Props) {
  const colors = useTheme();
  const cover = useCoverPreview({ value: fields.coverUrl, kind: 'article', generation, localImages, onSessionError: onError });
  const [categories, setCategories] = useState<ArticleCategory[]>([]);
  const [tagOptions, setTagOptions] = useState<ArticleTag[]>([]);
  const [optionsError, setOptionsError] = useState(false);
  const [attempt, setAttempt] = useState(0);
  const [focusedField, setFocusedField] = useState<string | null>(null);

  useEffect(() => {
    if (!editable) return;
    let active = true;
    function failed(error: unknown) {
      if (!active) return;
      setOptionsError(true);
      onError(error);
    }
    if (queryCategories) {
      void readArticleOptions(generation, 'categories').then((items) => {
        if (active) setCategories(items);
      }, failed);
    }
    if (queryTags) {
      void readArticleOptions(generation, 'tags').then((items) => {
        if (active) setTagOptions(items);
      }, failed);
    }
    return () => {
      active = false;
    };
  }, [attempt, editable, generation, onError, queryCategories, queryTags]);

  // 选项尚未加载或没有查询权限时，仍需显示文章原有的分类与标签。
  const visibleCategories = new Map(categories.map((item) => [item.categoryId, item]));
  if (category && !visibleCategories.has(category.categoryId)) visibleCategories.set(category.categoryId, category);
  const visibleTags = new Map(tagOptions.map((item) => [item.tagId, item]));
  for (const tag of tags) {
    if (!visibleTags.has(tag.tagId)) visibleTags.set(tag.tagId, tag);
  }

  function textField(label: string, key: 'summary' | 'coverUrl' | 'originalUrl', maxLength: number) {
    const multiline = key === 'summary';
    return (
      <View style={styles.group}>
        <ThemedText type="caption" themeColor="textSecondary" style={styles.sectionLabel}>
          {label}
        </ThemedText>
        <TextInput
          accessibilityLabel={label}
          placeholder={`输入${label}`}
          placeholderTextColor={colors.textMuted}
          editable={editable && (key !== 'coverUrl' || !(coverUpload?.saving || coverUpload?.uploading))}
          multiline={multiline}
          autoCapitalize="none"
          autoCorrect={false}
          maxLength={maxLength}
          value={fields[key] ?? ''}
          onFocus={() => setFocusedField(key)}
          onBlur={() => setFocusedField((current) => (current === key ? null : current))}
          onChangeText={(text) => update({ [key]: key === 'summary' ? text : text || null })}
          style={[
            styles.input,
            multiline && styles.multilineInput,
            {
              backgroundColor: colors.surface,
              borderColor: focusedField === key ? colors.info : colors.inputBorder,
              color: colors.text,
            },
          ]}
        />
      </View>
    );
  }

  function option(label: string, selected: boolean, change: () => void, enabled = editable) {
    return (
      <PressableScale
        key={label}
        accessibilityRole="button"
        accessibilityLabel={label}
        accessibilityState={{ selected, disabled: !enabled }}
        disabled={!enabled}
        pressedScale={0.95}
        reboundScale={1.02}
        onPress={change}
        style={[
          styles.option,
          {
            backgroundColor: selected ? colors.infoSoft : colors.surface,
            borderColor: selected ? colors.info : colors.border,
          },
        ]}>
        <ThemedText style={[styles.optionText, { color: selected ? colors.info : colors.text }]}>
          {label}
        </ThemedText>
      </PressableScale>
    );
  }

  return (
    <ArticleSheet title="文章设置" close={close}>
      <View style={[styles.coverPanel, { backgroundColor: colors.surface, borderColor: colors.border }]}>
        <ThemedText type="smallBold">文章封面</ThemedText>
        <ImageUploadField
          kind="article"
          {...cover}
          generation={generation}
          uploading={coverUpload?.saving || coverUpload?.uploading}
          uploadDisabled={coverUpload?.disabled}
          uploadLabel={coverUpload?.label}
          busyLabel={coverUpload?.saving ? '正在保存草稿…' : undefined}
          progress={uploadProgress}
          notice={coverUpload?.notice?.text}
          onUpload={coverUpload && (() => void coverUpload.onPress())}
          onRetry={coverUpload && !coverUpload.saving && !coverUpload.uploading ? coverUpload.retry : undefined}
        />
        <FileUploadProgress progress={uploadProgress} />
        {coverUpload?.retry && !coverUpload.uploading && (
          <ActionButton label="重试上传" variant="ghost" disabled={coverUpload.saving} onPress={coverUpload.retry} />
        )}
        {coverUpload?.notice && (
          <ThemedText type="caption" themeColor={coverUpload.notice.error ? 'danger' : 'success'} accessibilityLiveRegion="polite">
            {coverUpload.notice.text}
          </ThemedText>
        )}
      </View>
      {textField('封面链接', 'coverUrl', 2048)}
      {optionsError && (
        <ActionButton
          label="选项加载失败，重试"
          variant="danger"
          onPress={() => {
            setOptionsError(false);
            setAttempt(attempt + 1);
          }}
        />
      )}

      <View style={styles.group}>
        <ThemedText type="caption" themeColor="textSecondary" style={styles.sectionLabel}>
          分类
        </ThemedText>
        <View style={styles.options}>
          {((queryCategories && editable) || fields.categoryId === null) &&
            option('无分类', fields.categoryId === null, () => update({ categoryId: null }), editable && queryCategories)}
          {[...visibleCategories.values()]
            .filter((item) => (editable && queryCategories) || item.categoryId === fields.categoryId)
            .map((item) =>
              option(
                item.categoryName,
                item.categoryId === fields.categoryId,
                () => update({ categoryId: item.categoryId }),
                editable && queryCategories,
              ),
            )}
        </View>
      </View>

      <View style={styles.group}>
        <ThemedText type="caption" themeColor="textSecondary" style={styles.sectionLabel}>
          标签
        </ThemedText>
        <View style={styles.options}>
          {[...visibleTags.values()]
            .filter((item) => (editable && queryTags) || fields.tagIds.includes(item.tagId))
            .map((item) => {
              const selected = fields.tagIds.includes(item.tagId);
              return option(
                `#${item.tagName}`,
                selected,
                () =>
                  update({
                    tagIds: selected
                      ? fields.tagIds.filter((id) => id !== item.tagId)
                      : [...fields.tagIds, item.tagId],
                  }),
                editable && queryTags && (selected || fields.tagIds.length < 20),
              );
            })}
          {!fields.tagIds.length && !visibleTags.size && (
            <ThemedText type="small" themeColor="textMuted">
              无标签
            </ThemedText>
          )}
        </View>
      </View>

      <View style={styles.group}>
        <ThemedText type="caption" themeColor="textSecondary" style={styles.sectionLabel}>
          可见范围
        </ThemedText>
        <View style={styles.options}>
          {option('公开', fields.visibility === 1, () => update({ visibility: 1 }))}
          {option('私密', fields.visibility === 2, () => update({ visibility: 2 }))}
        </View>
      </View>

      <View style={styles.group}>
        <ThemedText type="caption" themeColor="textSecondary" style={styles.sectionLabel}>
          来源
        </ThemedText>
        <View style={styles.options}>
          {([1, 2, 3] as const).map((articleType) =>
            option(
              ['原创', '转载', '翻译'][articleType - 1],
              fields.articleType === articleType,
              () => update(articleType === 1 ? { articleType, originalUrl: null } : { articleType }),
            ),
          )}
        </View>
      </View>

      {fields.articleType !== 1 && textField('原文链接', 'originalUrl', 2048)}
      {textField('摘要', 'summary', 500)}

      <View
        style={[
          styles.switchGroup,
          { backgroundColor: colors.surface, borderColor: colors.hairline },
        ]}>
        <View style={styles.switchRow}>
          <ThemedText type="smallBold">置顶</ThemedText>
          <ElasticSwitch
            accessibilityLabel="置顶"
            disabled={!editable}
            value={fields.isTop === 1}
            onValueChange={(value) => update({ isTop: value ? 1 : 0 })}
          />
        </View>
        <View style={[styles.divider, { backgroundColor: colors.hairline }]} />
        <View style={styles.switchRow}>
          <ThemedText type="smallBold">允许评论</ThemedText>
          <ElasticSwitch
            accessibilityLabel="允许评论"
            disabled={!editable}
            value={fields.allowComment === 1}
            onValueChange={(value) => update({ allowComment: value ? 1 : 0 })}
          />
        </View>
      </View>
    </ArticleSheet>
  );
}

const styles = StyleSheet.create({
  coverPanel: {
    gap: 10,
    padding: 12,
    borderWidth: StyleSheet.hairlineWidth,
    borderRadius: Radii.card,
  },
  group: {
    gap: 8,
  },
  sectionLabel: {
    paddingLeft: 2,
  },
  input: {
    minHeight: 48,
    borderRadius: Radii.control,
    borderWidth: 1,
    paddingHorizontal: 13,
    paddingVertical: 10,
    fontSize: 14.5,
  },
  multilineInput: {
    minHeight: 84,
    textAlignVertical: 'top',
  },
  options: {
    flexDirection: 'row',
    gap: 8,
    flexWrap: 'wrap',
  },
  option: {
    minHeight: 48,
    minWidth: 48,
    paddingHorizontal: 14,
    borderRadius: Radii.pill,
    borderWidth: 1,
    alignItems: 'center',
    justifyContent: 'center',
  },
  optionText: {
    fontSize: 13,
    fontWeight: '600',
  },
  switchGroup: {
    borderRadius: Radii.card,
    borderWidth: 1,
    overflow: 'hidden',
  },
  switchRow: {
    minHeight: 52,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 16,
    paddingVertical: 4,
  },
  divider: {
    height: StyleSheet.hairlineWidth,
    marginLeft: 16,
  },
});
