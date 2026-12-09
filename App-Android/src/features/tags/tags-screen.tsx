import { router, useFocusEffect } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Pressable, StyleSheet, TextInput, useColorScheme, View } from 'react-native';

import {
  batchDeleteTags,
  createTag,
  prepareTagBatchItems,
  readTagDetail,
  readTags,
  updateTag,
  type TagItem,
} from '@/api/tag';
import { AdminScreen } from '@/components/admin-screen';
import { BottomSheet } from '@/components/bottom-sheet';
import { DetailCard, DetailRow } from '@/components/detail-card';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ResourceEmptyCard, ResourceErrorCard, ResourceListSkeleton, type ResourcePageError } from '@/components/resource-state-view';
import { SelectionBar, SelectionCheckbox, selectionCardStyle, type SelectionAction } from '@/components/selection-bar';
import { ThemedText } from '@/components/themed-text';
import { ToolbarButton } from '@/components/toolbar-button';
import { ToastPill, type ToastTone } from '@/components/toast-pill';
import { DASHBOARD_HREF } from '@/constants/routes';
import { cardShadow, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { isSessionEnded, SessionError, sessionErrorText } from '@/lib/api-client';
import { canBrowseTags, hasPermission, useSession } from '@/session/session';

const SLUG_PATTERN = /^[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*$/;

/** 标签管理页面：支持标签查询、详情查看、新建、编辑（含 412 冲突重读）及批量删除。 */
export default function TagsScreen() {
  const colors = useTheme();
  const isDark = useColorScheme() === 'dark';
  const { state, restore } = useSession();
  const account = state.phase === 'ready' && canBrowseTags(state.account) ? state.account : undefined;
  const generation = account?.generation;

  const canCreate = !!account && hasPermission(account, 'blog:tag:create');
  const canUpdate = !!account && hasPermission(account, 'blog:tag:update');
  const canDelete = !!account && hasPermission(account, 'blog:tag:delete');

  const [search, setSearch] = useState('');
  const [searchFocused, setSearchFocused] = useState(false);
  const [keyword, setKeyword] = useState('');

  const [rows, setRows] = useState<TagItem[]>([]);
  const [total, setTotal] = useState('0');
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<ResourcePageError>();

  const [selecting, setSelecting] = useState(false);
  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const [batchBusy, setBatchBusy] = useState(false);
  const [confirmDeleteIds, setConfirmDeleteIds] = useState<string[] | null>(null);

  const [detailId, setDetailId] = useState<string | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detailError, setDetailError] = useState('');
  const [detailData, setDetailData] = useState<{ tag: TagItem; revision: string } | null>(null);

  const [editorMode, setEditorMode] = useState<'create' | 'edit' | null>(null);
  const [editId, setEditId] = useState<string | null>(null);
  const [editRevision, setEditRevision] = useState<string | null>(null);
  const [nameInput, setNameInput] = useState('');
  const [slugInput, setSlugInput] = useState('');
  const [formError, setFormError] = useState('');
  const [formConflict, setFormConflict] = useState(false);
  const [saving, setSaving] = useState(false);

  const [notice, setNotice] = useState<{ text: string; tone: ToastTone }>();

  const requestNumber = useRef(0);
  const detailRequest = useRef(0);
  const paging = useRef(false);

  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(() => setNotice(undefined), 3800);
    return () => clearTimeout(timer);
  }, [notice]);

  const activeSelecting = canDelete && selecting;

  /** 分页加载标签列表，通过请求序号丢弃过期响应。 */
  const load = useCallback(
    async (nextPage: number, pullRefresh = false) => {
      if (!generation || paging.current) return;
      paging.current = true;
      const attempt = ++requestNumber.current;
      setLoading(true);
      if (pullRefresh) setRefreshing(true);
      setError(undefined);
      if (nextPage === 1 && !pullRefresh) {
        setPage(0);
        setTotalPages(0);
        setRows([]);
      }
      try {
        const result = await readTags(generation, { page: nextPage, pageSize: 20, keyword: keyword || undefined });
        if (attempt !== requestNumber.current) return;
        setRows((current) => (nextPage === 1 ? result.records : [...current, ...result.records]));
        if (nextPage === 1) {
          const loadedIds = new Set(result.records.map((row) => row.tagId));
          setSelectedIds((current) => current.length ? current.filter((id) => loadedIds.has(id)) : current);
        }
        setTotal(result.total);
        setPage(result.page);
        setTotalPages(Number(result.totalPages));
      } catch (failure) {
        if (attempt !== requestNumber.current) return;
        if (isSessionEnded(failure)) void restore();
        else setError({ message: sessionErrorText(failure, '标签加载失败'), page: nextPage, pullRefresh });
      } finally {
        if (attempt === requestNumber.current) {
          paging.current = false;
          setLoading(false);
          setRefreshing(false);
        }
      }
    },
    [generation, keyword, restore],
  );

  useFocusEffect(
    useCallback(() => {
      void load(1);
      return () => {
        requestNumber.current += 1;
        detailRequest.current += 1;
        paging.current = false;
      };
    }, [load]),
  );

  /** 重置列表分页与选中状态，并作废在途列表请求。 */
  function clearResults() {
    requestNumber.current += 1;
    paging.current = false;
    setRows([]);
    setPage(0);
    setTotalPages(0);
    setError(undefined);
    setLoading(true);
    setSelectedIds([]);
  }

  /** 提交搜索关键词，关键词变化时重置并重新查询。 */
  function submitSearch() {
    const text = search.trim();
    if (text === keyword) return;
    clearResults();
    setKeyword(text);
  }

  /** 清空搜索框并在存在有效关键词时刷新列表。 */
  function clearSearch() {
    setSearch('');
    if (!keyword) return;
    clearResults();
    setKeyword('');
  }

  /** 拉取单个标签详情并在底部抽屉展示。 */
  const openDetail = useCallback(
    async (id: string) => {
      if (!generation) return;
      const attempt = ++detailRequest.current;
      setDetailId(id);
      setDetailData(null);
      setDetailError('');
      setDetailLoading(true);
      try {
        const result = await readTagDetail(generation, id);
        if (attempt !== detailRequest.current) return;
        setDetailData(result);
      } catch (failure) {
        if (attempt !== detailRequest.current) return;
        if (isSessionEnded(failure)) {
          setDetailId(null);
          void restore();
        } else {
          setDetailError(sessionErrorText(failure, '标签详情加载失败'));
        }
      } finally {
        if (attempt === detailRequest.current) {
          setDetailLoading(false);
        }
      }
    },
    [generation, restore],
  );

  /** 打开新建标签表单并重置输入与错误状态。 */
  function openCreate() {
    setEditorMode('create');
    setEditId(null);
    setEditRevision(null);
    setNameInput('');
    setSlugInput('');
    setFormError('');
    setFormConflict(false);
  }

  /** 打开编辑标签表单并回填当前标签信息与版本号。 */
  function openEdit(tag: TagItem, revision: string) {
    setDetailId(null);
    setEditorMode('edit');
    setEditId(tag.tagId);
    setEditRevision(revision);
    setNameInput(tag.tagName);
    setSlugInput(tag.slug);
    setFormError('');
    setFormConflict(false);
  }

  /** 编辑发生 412 版本冲突后，重读最新标签版本号以便重新保存。 */
  async function reloadEditRevision() {
    if (!generation || !editId) return;
    setSaving(true);
    try {
      const latest = await readTagDetail(generation, editId);
      setEditRevision(latest.revision);
      setFormConflict(false);
      setFormError('');
      setNotice({
        text: `已读取最新标签（${latest.tag.tagName} / ${latest.tag.slug}），请核对后重新保存`,
        tone: 'warning',
      });
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setFormError(sessionErrorText(failure, '重新读取标签失败'));
    } finally {
      setSaving(false);
    }
  }

  /** 校验标签名称与 Slug 并提交新建或更新请求，冲突时提示重读版本。 */
  async function submitForm() {
    if (!generation || !editorMode) return;
    // 1. 校验标签名称与 URL 标识格式。
    const tagName = nameInput.trim();
    const slug = slugInput.trim();
    if (!tagName || tagName.length > 64) {
      setFormError('请输入 1～64 字的标签名称');
      return;
    }
    if (!slug || slug.length > 100 || !SLUG_PATTERN.test(slug)) {
      setFormError('Slug 只能包含字母、数字及单个连字符，不能含空格');
      return;
    }

    // 2. 按新建或编辑模式提交请求并刷新列表首页。
    setSaving(true);
    setFormError('');
    setFormConflict(false);
    try {
      if (editorMode === 'create') {
        await createTag(generation, { tagName, slug });
        setNotice({ text: '标签已创建', tone: 'success' });
      } else if (editId && editRevision) {
        await updateTag(generation, editId, editRevision, { tagName, slug });
        setNotice({ text: '标签已更新', tone: 'success' });
      }
      setEditorMode(null);
      await load(1, true);
    } catch (failure) {
      // 3. 处理会话失效与 412 版本冲突提示。
      if (isSessionEnded(failure)) {
        setEditorMode(null);
        void restore();
      } else if (failure instanceof SessionError && (failure.status === 412 || failure.code === 'REVISION_CONFLICT')) {
        setFormConflict(true);
        setFormError('该标签已被其他人修改，请先重新读取最新版本再提交');
      } else {
        setFormError(sessionErrorText(failure, '保存标签失败'));
      }
    } finally {
      setSaving(false);
    }
  }

  /** 批量删除选中的标签，提交前先拉取各标签最新版本。 */
  async function executeDelete() {
    if (!generation || !confirmDeleteIds || confirmDeleteIds.length === 0) return;
    const ids = confirmDeleteIds;
    setConfirmDeleteIds(null);
    const op = requestNumber.current;
    setBatchBusy(true);
    try {
      // 1. 拉取目标标签最新版本并提交批量删除请求。
      const items = await prepareTagBatchItems(generation, ids, () => op !== requestNumber.current);
      await batchDeleteTags(generation, items);
      // 2. 清理多选与关联详情状态，随后刷新列表首页。
      setNotice({ text: `已删除 ${ids.length} 个标签`, tone: 'warning' });
      setSelectedIds([]);
      setSelecting(false);
      if (detailId && ids.includes(detailId)) {
        setDetailId(null);
        setDetailData(null);
      }
      await load(1, true);
    } catch (failure) {
      if (failure instanceof SessionError && failure.code === 'ABORTED') return;
      if (isSessionEnded(failure)) void restore();
      else setNotice({ text: sessionErrorText(failure, '删除标签失败'), tone: 'error' });
    } finally {
      setBatchBusy(false);
    }
  }

  /** 切换单个标签的选中状态。 */
  function toggleSelected(id: string) {
    setSelectedIds((current) => (current.includes(id) ? current.filter((item) => item !== id) : [...current, id]));
  }

  const allVisibleSelected = rows.length > 0 && rows.every((row) => selectedIds.includes(row.tagId));

  const selectionActions: SelectionAction[] = canDelete
    ? [
        {
          key: 'delete',
          label: '删除所选',
          variant: 'danger',
          onPress: () => setConfirmDeleteIds([...selectedIds]),
        },
      ]
    : [];

  if (!account) return null;

  return (
    <>
    <AdminScreen
      title="标签管理"
      leading={
        <PressableScale
          accessibilityRole="button"
          accessibilityLabel="返回"
          onPress={() => (router.canGoBack() ? router.back() : router.replace(DASHBOARD_HREF))}
          style={styles.backButton}>
          <SymbolView name={{ ios: 'chevron.left', android: 'arrow_back' }} size={20} tintColor={colors.text} accessible={false} />
        </PressableScale>
      }
      accessory={
        <View style={styles.headerActions}>
          {canDelete && (
            <ToolbarButton
              icon={selecting ? 'close' : 'select'}
              label={selecting ? '退出多选' : '多选'}
              active={selecting}
              onPress={() => {
                setSelecting((flag) => !flag);
                setSelectedIds([]);
              }}
            />
          )}
          {canCreate && (
            <ActionButton
              label="新建"
              onPress={openCreate}
              leading={<SymbolView name={{ ios: 'plus', android: 'add' }} size={16} tintColor={colors.actionText} accessible={false} />}
              style={styles.compactButton}
            />
          )}
        </View>
      }
      refreshing={refreshing}
      onRefresh={() => void load(1, true)}>
      <View
        style={[
          styles.searchBar,
          { backgroundColor: colors.surface, borderColor: searchFocused ? colors.selectionBorder : colors.hairline },
          cardShadow(isDark),
        ]}>
        <Pressable accessibilityRole="button" accessibilityLabel="搜索" onPress={submitSearch} style={styles.searchIcon}>
          <SymbolView
            name={{ ios: 'magnifyingglass', android: 'search' }}
            size={17}
            tintColor={searchFocused ? colors.text : colors.textMuted}
            accessible={false}
          />
        </Pressable>
        <TextInput
          accessibilityLabel="搜索标签"
          placeholder="搜索标签名称"
          placeholderTextColor={colors.textMuted}
          maxLength={100}
          returnKeyType="search"
          value={search}
          onFocus={() => setSearchFocused(true)}
          onBlur={() => setSearchFocused(false)}
          onChangeText={setSearch}
          onSubmitEditing={submitSearch}
          style={[styles.searchInput, { color: colors.text }]}
        />
        {search.length > 0 && (
          <Pressable accessibilityRole="button" accessibilityLabel="清除搜索" onPress={clearSearch} style={styles.clearIcon}>
            <SymbolView name={{ ios: 'xmark.circle.fill', android: 'close' }} size={16} tintColor={colors.textMuted} accessible={false} />
          </Pressable>
        )}
      </View>

      {activeSelecting && (
        <SelectionBar
          selectedCount={selectedIds.length}
          allVisibleSelected={allVisibleSelected}
          busy={batchBusy}
          onToggleSelectAll={() => setSelectedIds(allVisibleSelected ? [] : rows.map((row) => row.tagId))}
          onExit={() => {
            setSelecting(false);
            setSelectedIds([]);
          }}
          actions={selectionActions}
        />
      )}

      {!loading && rows.length > 0 && (
        <ThemedText type="caption" themeColor="textMuted">
          共 {total} 个标签
        </ThemedText>
      )}

      {loading && rows.length === 0 && <ResourceListSkeleton label="正在加载标签" />}

      <View style={styles.listStack}>
        {rows.map((row) => {
          const checked = selectedIds.includes(row.tagId);
          return (
            <PressableScale
              key={row.tagId}
              accessibilityRole="button"
              accessibilityLabel={row.tagName}
              accessibilityState={selecting ? { selected: checked } : undefined}
              onPress={() => (selecting ? toggleSelected(row.tagId) : void openDetail(row.tagId))}
              onLongPress={() => {
                if (!canDelete) return;
                setSelecting(true);
                setSelectedIds((current) => (current.includes(row.tagId) ? current : [...current, row.tagId]));
              }}
              style={[
                styles.card,
                selectionCardStyle(colors, checked),
                cardShadow(isDark),
              ]}>
              <View style={styles.rowBetween}>
                <View style={styles.rowLeft}>
                  {selecting && <SelectionCheckbox selected={checked} />}
                  <ThemedText style={styles.itemTitle}>#{row.tagName}</ThemedText>
                </View>
                <SymbolView name={{ ios: 'chevron.right', android: 'chevron_right' }} size={16} tintColor={colors.textMuted} accessible={false} />
              </View>
              <ThemedText type="code" themeColor="textMuted">
                /{row.slug}
              </ThemedText>
            </PressableScale>
          );
        })}
      </View>

      {!loading && error ? <ResourceErrorCard message={error.message} onRetry={() => void load(error.page, error.pullRefresh)} /> : null}
      {!loading && !error && rows.length === 0 && (
        <ResourceEmptyCard icon={{ ios: 'tag', android: 'label' }} title="暂无标签" />
      )}
      {!loading && !error && page < totalPages && (
        <ActionButton label="加载更多" variant="secondary" onPress={() => void load(page + 1)} />
      )}

      {detailId && (
        <BottomSheet
          title="标签详情"
          compact
          close={() => {
            setDetailId(null);
            setDetailData(null);
            setDetailError('');
          }}>
          {detailLoading ? (
            <View style={styles.loadingBox}>
              <ActivityIndicator color={colors.text} />
            </View>
          ) : detailError ? (
            <ResourceErrorCard message={detailError} onRetry={() => void openDetail(detailId)} />
          ) : detailData ? (
            <View style={styles.detailStack}>
              <DetailCard>
                <DetailRow label="标签名称" value={detailData.tag.tagName} />
                <DetailRow label="URL 标识" value={detailData.tag.slug} mono />
                <DetailRow label="标签 ID" value={detailData.tag.tagId} mono />
                {detailData.tag.createTime && (
                  <DetailRow label="创建时间" value={new Date(detailData.tag.createTime).toLocaleString('zh-CN', { hour12: false })} mono />
                )}
                {detailData.tag.updateTime && (
                  <DetailRow label="更新时间" value={new Date(detailData.tag.updateTime).toLocaleString('zh-CN', { hour12: false })} mono />
                )}
              </DetailCard>
              <View style={styles.sheetActions}>
                {canUpdate && (
                  <ActionButton
                    label="编辑"
                    onPress={() => openEdit(detailData.tag, detailData.revision)}
                    style={styles.sheetBtn}
                  />
                )}
                {canDelete && (
                  <ActionButton
                    label="删除"
                    variant="danger"
                    onPress={() => setConfirmDeleteIds([detailData.tag.tagId])}
                    style={styles.sheetBtn}
                  />
                )}
              </View>
            </View>
          ) : null}
        </BottomSheet>
      )}

      {editorMode && (
        <BottomSheet
          title={editorMode === 'create' ? '新建标签' : '编辑标签'}
          compact
          dismissDisabled={saving}
          close={() => setEditorMode(null)}>
          <View style={styles.formStack}>
            <View style={styles.fieldGroup}>
              <ThemedText type="smallBold" themeColor="textSecondary">
                标签名称
              </ThemedText>
              <TextInput
                accessibilityLabel="标签名称"
                placeholder="例如：Android"
                placeholderTextColor={colors.textMuted}
                maxLength={64}
                value={nameInput}
                onChangeText={setNameInput}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            <View style={styles.fieldGroup}>
              <ThemedText type="smallBold" themeColor="textSecondary">
                URL 标识（Slug）
              </ThemedText>
              <TextInput
                accessibilityLabel="标签 Slug"
                placeholder="例如：android-dev"
                placeholderTextColor={colors.textMuted}
                autoCapitalize="none"
                maxLength={100}
                value={slugInput}
                onChangeText={setSlugInput}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            {!!formError && (
              <ThemedText accessibilityRole="alert" type="small" themeColor="danger">
                {formError}
              </ThemedText>
            )}
            <View style={styles.sheetActions}>
              {formConflict ? (
                <ActionButton
                  label="重读最新版本"
                  variant="secondary"
                  loading={saving}
                  disabled={saving}
                  onPress={() => void reloadEditRevision()}
                  style={styles.sheetBtn}
                />
              ) : (
                <ActionButton
                  label="取消"
                  variant="secondary"
                  disabled={saving}
                  onPress={() => setEditorMode(null)}
                  style={styles.sheetBtn}
                />
              )}
              <ActionButton
                label="保存"
                loading={saving}
                disabled={saving}
                onPress={() => void submitForm()}
                style={styles.sheetBtn}
              />
            </View>
          </View>
        </BottomSheet>
      )}

      {confirmDeleteIds && (
        <BottomSheet title="删除标签" compact close={() => setConfirmDeleteIds(null)}>
          <View style={[styles.warnBox, { backgroundColor: colors.dangerSoft, borderColor: colors.dangerBorder }]}>
            <ThemedText type="small" themeColor="danger">
              确认删除选中的 {confirmDeleteIds.length} 个标签？删除后将解除与文章的标签关联且不可恢复。
            </ThemedText>
          </View>
          <View style={styles.sheetActions}>
            <ActionButton label="取消" variant="secondary" onPress={() => setConfirmDeleteIds(null)} style={styles.sheetBtn} />
            <ActionButton label="确认删除" variant="danger" onPress={() => void executeDelete()} style={styles.sheetBtn} />
          </View>
        </BottomSheet>
      )}

    </AdminScreen>
    <ToastPill message={notice?.text} tone={notice?.tone} />
    </>
  );
}

const styles = StyleSheet.create({
  backButton: {
    width: 44,
    height: 44,
    alignItems: 'center',
    justifyContent: 'center',
  },
  headerActions: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  compactButton: {
    minHeight: 42,
    paddingHorizontal: 12,
  },
  searchBar: {
    minHeight: 48,
    borderRadius: 14,
    borderWidth: 1,
    flexDirection: 'row',
    alignItems: 'center',
    paddingHorizontal: 2,
  },
  searchIcon: {
    width: 44,
    height: 44,
    alignItems: 'center',
    justifyContent: 'center',
  },
  searchInput: {
    flex: 1,
    minHeight: 44,
    fontSize: 14.5,
    paddingVertical: 0,
  },
  clearIcon: {
    width: 44,
    height: 44,
    alignItems: 'center',
    justifyContent: 'center',
  },
  listStack: {
    gap: 10,
  },
  card: {
    borderRadius: Radii.card,
    padding: 15,
    gap: 6,
  },
  rowBetween: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 8,
  },
  rowLeft: {
    flex: 1,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  itemTitle: {
    fontSize: 15.5,
    fontWeight: '600',
  },
  loadingBox: {
    paddingVertical: 24,
    alignItems: 'center',
  },
  detailStack: {
    gap: 12,
  },
  formStack: {
    gap: 14,
  },
  fieldGroup: {
    gap: 6,
  },
  input: {
    minHeight: 46,
    borderRadius: Radii.control,
    borderWidth: 1,
    paddingHorizontal: 12,
    fontSize: 14.5,
  },
  warnBox: {
    borderRadius: Radii.control,
    borderWidth: 1,
    padding: 12,
  },
  sheetActions: {
    flexDirection: 'row',
    gap: 10,
    marginTop: 4,
  },
  sheetBtn: {
    flex: 1,
  },
});
