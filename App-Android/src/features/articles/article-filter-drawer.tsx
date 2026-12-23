import { useEffect, useState } from 'react';
import { StyleSheet, TextInput, View } from 'react-native';

import { readArticleOptions, type ArticleFilters } from '@/api/article';
import { FilterDrawer, FilterOptionGroup } from '@/components/filter-drawer';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ThemedText } from '@/components/themed-text';
import { Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { isSessionEnded } from '@/lib/api-client';

export const emptyArticleFilters: ArticleFilters = {
  status: null,
  visibility: null,
  categoryId: '',
  tagId: '',
  authorId: '',
};

type Option = { label: string; value: string };
type OptionState = { options?: Option[]; failed?: boolean };

/**
 * 文章筛选面板
 * 只有具备对应查询权限时才加载分类和标签选项。
 */
export function ArticleFilterDrawer({
  generation, filters, queryCategories, queryTags, restore, close, reset, apply,
}: {
  generation: string;
  filters: ArticleFilters;
  queryCategories: boolean;
  queryTags: boolean;
  restore: () => Promise<void>;
  close: () => void;
  reset: () => void;
  apply: (filters: ArticleFilters) => void;
}) {
  const colors = useTheme();
  const [draft, setDraft] = useState(filters);
  const [category, setCategory] = useState<OptionState>({});
  const [tag, setTag] = useState<OptionState>({});
  const [attempt, setAttempt] = useState(0);
  const [authorError, setAuthorError] = useState(false);
  const [expanded, setExpanded] = useState<'categoryId' | 'tagId' | null>(null);
  const [searches, setSearches] = useState({ categoryId: '', tagId: '' });

  useEffect(() => {
    let active = true;
    function failed(setState: (state: OptionState) => void, error: unknown) {
      if (!active) return;
      setState({ failed: true });
      if (isSessionEnded(error)) void restore();
    }
    if (queryCategories) {
      void readArticleOptions(generation, 'categories').then((rows) => {
        if (active) setCategory({ options: rows.map((row) => ({ value: row.categoryId, label: row.categoryName })) });
      }).catch((error: unknown) => failed(setCategory, error));
    }
    if (queryTags) {
      void readArticleOptions(generation, 'tags').then((rows) => {
        if (active) setTag({ options: rows.map((row) => ({ value: row.tagId, label: row.tagName })) });
      }).catch((error: unknown) => failed(setTag, error));
    }
    return () => { active = false; };
  }, [attempt, generation, queryCategories, queryTags, restore]);

  function renderOptions(key: 'categoryId' | 'tagId', label: string, state: OptionState) {
    const value = draft[key];
    const longList = (state.options?.length ?? 0) > 8;
    const isExpanded = expanded === key;
    const search = isExpanded ? searches[key].trim().toLocaleLowerCase() : '';
    const selected = state.options?.find((option) => option.value === value);
    const matches = state.options?.filter((option) => option.label.toLocaleLowerCase().includes(search));
    const visible = longList && !isExpanded ? [] : matches ?? [];
    const options = [{ label: `全部${label}`, value: '' }, ...visible];
    if (value && !visible.some((option) => option.value === value)) {
      options.splice(1, 0, selected ?? { label: `${label} ID ${value}`, value });
    }

    return (
      <View style={styles.field}>
        <FilterOptionGroup
          label={label}
          options={options}
          value={value}
          onChange={(next) => setDraft((current) => ({ ...current, [key]: next }))}>
          {longList && (
            <PressableScale
              accessibilityRole="button"
              accessibilityState={{ expanded: isExpanded }}
              onPress={() => setExpanded(isExpanded ? null : key)}
              style={styles.expandButton}>
              <ThemedText type="smallBold" themeColor="info">
                {isExpanded ? `收起${label}` : `展开${label}`}
              </ThemedText>
            </PressableScale>
          )}
          {longList && isExpanded && (
            <TextInput
              accessibilityLabel={`搜索${label}`}
              placeholder={`搜索${label}`}
              placeholderTextColor={colors.textSecondary}
              value={searches[key]}
              onChangeText={(text) => setSearches((current) => ({ ...current, [key]: text }))}
              style={[styles.input, { color: colors.text, backgroundColor: colors.surface, borderColor: colors.inputBorder }]}
            />
          )}
        </FilterOptionGroup>
        {search && matches?.length === 0 && <ThemedText type="caption" themeColor="textSecondary">无匹配{label}</ThemedText>}
        {state.failed && <ThemedText type="caption" themeColor="danger">{label}加载失败</ThemedText>}
        {!state.options && !state.failed && <ThemedText type="caption" themeColor="textSecondary">正在加载…</ThemedText>}
      </View>
    );
  }

  function submit() {
    const authorId = draft.authorId.trim();
    if (authorId && !/^[1-9]\d{0,18}$/.test(authorId)) {
      setAuthorError(true);
      return;
    }
    apply({
      ...draft,
      authorId,
      categoryId: queryCategories ? draft.categoryId : '',
      tagId: queryTags ? draft.tagId : '',
    });
  }

  return (
    <FilterDrawer title="筛选文章" close={close} onReset={reset} onApply={submit}>
      <FilterOptionGroup<ArticleFilters['status']>
        label="发布状态"
        value={draft.status}
        onChange={(status) => setDraft((current) => ({ ...current, status }))}
        options={[
          { label: '全部', value: null },
          { label: '草稿', value: 0 },
          { label: '已发布', value: 1 },
          { label: '已下架', value: 2 },
        ]}
      />
      <FilterOptionGroup<ArticleFilters['visibility']>
        label="可见范围"
        value={draft.visibility}
        onChange={(visibility) => setDraft((current) => ({ ...current, visibility }))}
        options={[
          { label: '全部', value: null },
          { label: '公开', value: 1 },
          { label: '私密', value: 2 },
        ]}
      />
      {queryCategories && renderOptions('categoryId', '分类', category)}
      {queryTags && renderOptions('tagId', '标签', tag)}
      {(category.failed || tag.failed) && (
        <ActionButton label="重新加载分类和标签" variant="secondary" onPress={() => setAttempt(attempt + 1)} />
      )}
      <View style={styles.field}>
        <ThemedText type="smallBold" themeColor="textSecondary">作者 ID</ThemedText>
        <TextInput
          accessibilityLabel="作者 ID"
          keyboardType="number-pad"
          placeholder="全部作者"
          placeholderTextColor={colors.textSecondary}
          value={draft.authorId}
          onChangeText={(authorId) => {
            setDraft((current) => ({ ...current, authorId }));
            setAuthorError(false);
          }}
          style={[styles.input, { color: colors.text, backgroundColor: colors.surface, borderColor: authorError ? colors.danger : colors.inputBorder }]}
        />
        {authorError && <ThemedText type="caption" themeColor="danger">请输入不带前导零的 1–19 位数字</ThemedText>}
      </View>
    </FilterDrawer>
  );
}

const styles = StyleSheet.create({
  field: { gap: 6 },
  expandButton: {
    alignSelf: 'flex-start',
    justifyContent: 'center',
    minHeight: 48,
    paddingHorizontal: 8,
  },
  input: {
    minHeight: 48,
    borderRadius: Radii.control,
    borderWidth: 1,
    paddingHorizontal: 12,
    fontSize: 14,
  },
});
