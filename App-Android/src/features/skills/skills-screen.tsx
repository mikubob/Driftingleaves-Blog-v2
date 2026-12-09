import { router, useFocusEffect } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Pressable, StyleSheet, TextInput, useColorScheme, View } from 'react-native';

import { pickAdminFile, uploadDisplayImage } from '@/api/file';
import {
  batchDeleteSkills,
  batchUpdateSkillStatus,
  createSkill,
  prepareSkillBatchItems,
  readSkillDetail,
  readSkills,
  readSkillSortOrder,
  saveSkillSortOrder,
  updateSkill,
  type SkillItem,
  type SkillStatus,
} from '@/api/skill';
import { AdminBadge } from '@/components/admin-badge';
import { AdminScreen } from '@/components/admin-screen';
import { BottomSheet } from '@/components/bottom-sheet';
import { DetailCard, DetailRow } from '@/components/detail-card';
import { ElasticSwitch } from '@/components/elastic-switch';
import { ManualOrderSheet } from '@/components/manual-order-sheet';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ResourceEmptyCard, ResourceErrorCard, ResourceListSkeleton, type ResourcePageError } from '@/components/resource-state-view';
import { SegmentedControl } from '@/components/segmented-control';
import { SelectionBar, SelectionCheckbox, selectionCardStyle, type SelectionAction } from '@/components/selection-bar';
import { ThemedText } from '@/components/themed-text';
import { ToolbarButton } from '@/components/toolbar-button';
import { ToastPill, type ToastTone } from '@/components/toast-pill';
import { DASHBOARD_HREF } from '@/constants/routes';
import { cardShadow, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { useUploadProgress } from '@/hooks/use-upload-progress';
import { FileUploadProgress } from '@/components/file-upload-progress';
import { IconPreview } from '@/components/icon-preview';
import { isSessionEnded, SessionError, sessionErrorText } from '@/lib/api-client';
import { canBrowseSkills, hasAllScope, hasPermission, useSession } from '@/session/session';

type StatusTab = 'all' | '1' | '0';

/** 解析排序值输入，空字符串默认为 0，超出 32 位有符号整数范围返回 null。 */
function parseSortOrder(raw: string): number | null {
  const trimmed = raw.trim();
  if (!trimmed) return 0;
  if (!/^-?\d+$/.test(trimmed)) return null;
  const num = Number(trimmed);
  if (!Number.isSafeInteger(num) || num < -2147483648 || num > 2147483647) return null;
  return num;
}

/** 简历技能管理页面，支持状态筛选、关键词搜索、新建编辑、批量变更状态、删除及手动排序。 */
export default function SkillsScreen() {
  const colors = useTheme();
  const isDark = useColorScheme() === 'dark';
  const { state, restore } = useSession();
  const account = state.phase === 'ready' && canBrowseSkills(state.account) ? state.account : undefined;
  const generation = account?.generation;

  const canCreate = !!account && hasAllScope(account, 'cv:skill:create');
  const canUpdate = !!account && hasAllScope(account, 'cv:skill:update');
  const canDelete = !!account && hasAllScope(account, 'cv:skill:delete');
  const canUpload = !!account && hasPermission(account, 'blog:file:upload');

  const [search, setSearch] = useState('');
  const [keyword, setKeyword] = useState('');
  const [statusTab, setStatusTab] = useState<StatusTab>('all');

  const [rows, setRows] = useState<SkillItem[]>([]);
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
  const [orderOpen, setOrderOpen] = useState(false);

  const [detailId, setDetailId] = useState<string | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detailError, setDetailError] = useState('');
  const [detailData, setDetailData] = useState<{ skill: SkillItem; revision: string } | null>(null);

  const [editorMode, setEditorMode] = useState<'create' | 'edit' | null>(null);
  const [editId, setEditId] = useState<string | null>(null);
  const [editRevision, setEditRevision] = useState<string | null>(null);
  const [initialStatus, setInitialStatus] = useState<SkillStatus>(1);
  const [nameInput, setNameInput] = useState('');
  const [descInput, setDescInput] = useState('');
  const [iconInput, setIconInput] = useState('');
  const [sortInput, setSortInput] = useState('0');
  const [statusInput, setStatusInput] = useState<SkillStatus>(1);
  const [uploadingIcon, setUploadingIcon] = useState(false);
  const { progress, trackUpload } = useUploadProgress();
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

  const canAnyBatch = canUpdate || canDelete;
  const activeSelecting = canAnyBatch && selecting;

  /** 按当前状态与关键词分页加载技能列表，并通过请求序号丢弃过期响应。 */
  const load = useCallback(
    async (nextPage: number, pullRefresh = false) => {
      // 1. 校验会话与翻页锁，记录本次请求序号。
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

      // 2. 拉取技能分页数据并合并到列表状态。
      try {
        const statusFilter: SkillStatus | null = statusTab === 'all' ? null : (Number(statusTab) as SkillStatus);
        const result = await readSkills(generation, {
          page: nextPage,
          pageSize: 20,
          keyword: keyword || undefined,
          status: statusFilter,
        });
        if (attempt !== requestNumber.current) return;
        setRows((current) => (nextPage === 1 ? result.records : [...current, ...result.records]));
        if (nextPage === 1) {
          const loadedIds = new Set(result.records.map((row) => row.skillId));
          setSelectedIds((current) => current.length ? current.filter((id) => loadedIds.has(id)) : current);
        }
        setTotal(result.total);
        setPage(result.page);
        setTotalPages(Number(result.totalPages));
      } catch (failure) {
        if (attempt !== requestNumber.current) return;
        if (isSessionEnded(failure)) void restore();
        else setError({ message: sessionErrorText(failure, '简历技能加载失败'), page: nextPage, pullRefresh });
      } finally {
        // 3. 释放翻页锁并结束加载指示。
        if (attempt === requestNumber.current) {
          paging.current = false;
          setLoading(false);
          setRefreshing(false);
        }
      }
    },
    [generation, keyword, restore, statusTab],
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

  /** 重置分页数据与多选状态，并使在途列表请求失效。 */
  function resetPaging() {
    requestNumber.current += 1;
    paging.current = false;
    setRows([]);
    setPage(0);
    setTotalPages(0);
    setSelectedIds([]);
  }

  /** 提交搜索关键词，变化时重置分页重新查询。 */
  function submitSearch() {
    const text = search.trim();
    if (text === keyword) return;
    resetPaging();
    setKeyword(text);
  }

  /** 切换技能展示状态分栏。 */
  function switchTab(next: StatusTab) {
    if (next === statusTab) return;
    resetPaging();
    setStatusTab(next);
  }

  /** 切换单项技能的选中状态。 */
  function toggleSelect(id: string) {
    setSelectedIds((prev) => (prev.includes(id) ? prev.filter((item) => item !== id) : [...prev, id]));
  }

  /** 打开技能详情抽屉并读取最新详情与版本号。 */
  async function openDetail(skillId: string) {
    if (!generation) return;
    const attempt = ++detailRequest.current;
    setDetailId(skillId);
    setDetailLoading(true);
    setDetailError('');
    setDetailData(null);
    try {
      const result = await readSkillDetail(generation, skillId);
      if (attempt !== detailRequest.current) return;
      setDetailData(result);
    } catch (failure) {
      if (attempt !== detailRequest.current) return;
      if (isSessionEnded(failure)) {
        setDetailId(null);
        void restore();
      } else {
        setDetailError(sessionErrorText(failure, '技能详情加载失败'));
      }
    } finally {
      if (attempt === detailRequest.current) setDetailLoading(false);
    }
  }

  /** 打开新建技能表单并重置输入项。 */
  function openCreate() {
    setEditorMode('create');
    setEditId(null);
    setEditRevision(null);
    setInitialStatus(1);
    setNameInput('');
    setDescInput('');
    setIconInput('');
    setSortInput('0');
    setStatusInput(1);
    setFormError('');
    setFormConflict(false);
  }

  /** 从技能详情进入编辑表单并回显当前字段与版本号。 */
  function openEditFromDetail(data: { skill: SkillItem; revision: string }) {
    setDetailId(null);
    setEditorMode('edit');
    setEditId(data.skill.skillId);
    setEditRevision(data.revision);
    setInitialStatus(data.skill.status);
    setNameInput(data.skill.name);
    setDescInput(data.skill.description ?? '');
    setIconInput(data.skill.icon ?? '');
    setSortInput(String(data.skill.sortOrder));
    setStatusInput(data.skill.status);
    setFormError('');
    setFormConflict(false);
  }

  /** 发生版本冲突时重新读取最新技能详情，可选保留本地输入或重置为服务端内容。 */
  async function reloadEditVersion(keepInputs: boolean) {
    if (!generation || !editId) return;
    try {
      // 1. 拉取最新版本并更新版本号和初始状态。
      const latest = await readSkillDetail(generation, editId);
      setEditRevision(latest.revision);
      setInitialStatus(latest.skill.status);

      // 2. 不保留本地输入时用服务端数据重置表单。
      if (!keepInputs) {
        setNameInput(latest.skill.name);
        setDescInput(latest.skill.description ?? '');
        setIconInput(latest.skill.icon ?? '');
        setSortInput(String(latest.skill.sortOrder));
        setStatusInput(latest.skill.status);
      }

      // 3. 清除冲突状态并提示用户。
      setFormConflict(false);
      setFormError('');
      setNotice({
        text: keepInputs ? '已同步最新版本并保留当前输入' : '已重置为服务端最新内容',
        tone: 'neutral',
      });
    } catch (failure) {
      if (isSessionEnded(failure)) {
        setEditorMode(null);
        void restore();
      } else {
        setFormError(sessionErrorText(failure, '重新读取最新版本失败'));
      }
    }
  }

  /** 选择本地图片并上传为技能图标，成功后回填地址。 */
  async function pickAndUploadIcon() {
    if (!generation || uploadingIcon || saving) return;
    setFormError('');
    try {
      const picked = await pickAdminFile(generation, 'image');
      if (!picked) return;
      setUploadingIcon(true);
      const uploadedUrl = await trackUpload(picked.name, (onProgress) =>
        uploadDisplayImage(generation, picked.uri, 'ICON', onProgress),
      );
      setIconInput(uploadedUrl);
      setNotice({ text: '图标已上传，保存后生效', tone: 'success' });
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setFormError(sessionErrorText(failure, '图标上传失败'));
    } finally {
      setUploadingIcon(false);
    }
  }

  /** 校验并提交新建或编辑简历技能；编辑时若状态变化会使用最新版本号同步状态。 */
  async function submitEditor() {
    if (!generation || !editorMode || saving || uploadingIcon) return;

    // 1. 校验技能名称与排序值。
    const name = nameInput.trim();
    const sortOrder = parseSortOrder(sortInput);
    if (!name || name.length > 64) {
      setFormError('技能名称不能为空，且不超过 64 字');
      return;
    }
    if (sortOrder === null) {
      setFormError('排序须为有效整数');
      return;
    }

    // 2. 按新建或编辑模式提交资料；编辑时如状态变更则同步更新状态。
    setFormError('');
    setSaving(true);
    try {
      if (editorMode === 'create') {
        await createSkill(generation, {
          name,
          description: descInput.trim() || null,
          icon: iconInput.trim() || null,
          sortOrder,
          status: statusInput,
        });
        setEditorMode(null);
        setNotice({ text: '简历技能已创建', tone: 'success' });
        resetPaging();
        void load(1);
      } else if (editId && editRevision) {
        const saved = await updateSkill(generation, editId, editRevision, {
          name,
          description: descInput.trim() || null,
          icon: iconInput.trim() || null,
          sortOrder,
        });
        setEditRevision(saved.revision);
        if (statusInput !== initialStatus) {
          await batchUpdateSkillStatus(generation, [{ id: editId, revision: saved.revision }], statusInput);
          setInitialStatus(statusInput);
        }
        setEditorMode(null);
        setNotice({ text: '简历技能已保存', tone: 'success' });
        resetPaging();
        void load(1);
      }
    } catch (failure) {
      // 3. 区分会话失效、版本冲突与普通错误。
      if (isSessionEnded(failure)) {
        setEditorMode(null);
        void restore();
      } else if (failure instanceof SessionError && (failure.status === 412 || failure.code === 'REVISION_CONFLICT')) {
        setFormConflict(true);
        setFormError('该技能已被其他端修改，请读取最新版本后重新保存。');
      } else {
        setFormError(sessionErrorText(failure, '保存简历技能失败'));
      }
    } finally {
      setSaving(false);
    }
  }

  /** 批量更新技能展示状态，提交前先拉取各条记录最新版本号。 */
  async function runBatchStatus(ids: string[], nextStatus: SkillStatus) {
    if (!generation || batchBusy || ids.length === 0) return;
    setBatchBusy(true);
    try {
      // 1. 拉取目标技能最新版本号并提交批量状态更新。
      const items = await prepareSkillBatchItems(generation, ids);
      await batchUpdateSkillStatus(generation, items, nextStatus);

      // 2. 清理选择态与抽屉，刷新列表。
      setSelectedIds([]);
      setSelecting(false);
      setDetailId(null);
      setNotice({ text: `已将 ${ids.length} 项技能设为${nextStatus === 1 ? '展示中' : '已隐藏'}`, tone: 'success' });
      resetPaging();
      void load(1);
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setNotice({ text: sessionErrorText(failure, '状态变更失败'), tone: 'error' });
    } finally {
      setBatchBusy(false);
    }
  }

  /** 批量删除选中的简历技能，提交前先获取各条记录最新版本号。 */
  async function executeDelete(ids: string[]) {
    if (!generation || batchBusy || ids.length === 0) return;
    setBatchBusy(true);
    try {
      // 1. 拉取批量删除所需的版本凭证并执行删除。
      const items = await prepareSkillBatchItems(generation, ids);
      await batchDeleteSkills(generation, items);

      // 2. 关闭弹窗与详情抽屉，重置分页列表。
      setConfirmDeleteIds(null);
      setSelectedIds([]);
      setSelecting(false);
      setDetailId(null);
      setNotice({ text: `已删除 ${ids.length} 项简历技能`, tone: 'success' });
      resetPaging();
      void load(1);
    } catch (failure) {
      if (isSessionEnded(failure)) void restore();
      else setNotice({ text: sessionErrorText(failure, '删除简历技能失败'), tone: 'error' });
    } finally {
      setBatchBusy(false);
    }
  }

  if (!account) return null;

  const allVisibleSelected = rows.length > 0 && rows.every((row) => selectedIds.includes(row.skillId));
  const selectionActions: SelectionAction[] = [
    ...(canUpdate
      ? [
          { key: 'show', label: '展示', variant: 'success' as const, onPress: () => void runBatchStatus(selectedIds, 1) },
          { key: 'hide', label: '隐藏', variant: 'warning' as const, onPress: () => void runBatchStatus(selectedIds, 0) },
        ]
      : []),
    ...(canDelete
      ? [{ key: 'delete', label: '删除', variant: 'danger' as const, onPress: () => setConfirmDeleteIds([...selectedIds]) }]
      : []),
  ];

  return (
    <>
      <AdminScreen
        title="简历技能"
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
        accessory={
          <View style={styles.headerActions}>
            {canUpdate ? (
              <PressableScale
                accessibilityRole="button"
                accessibilityLabel="调整顺序"
                onPress={() => setOrderOpen(true)}
                style={[styles.iconBtn, { backgroundColor: colors.backgroundElement }]}>
                <SymbolView
                  name={{ ios: 'arrow.up.arrow.down', android: 'swap_vert' }}
                  size={18}
                  tintColor={colors.text}
                  accessible={false}
                />
              </PressableScale>
            ) : null}
            {canAnyBatch ? (
              <ToolbarButton
                icon={activeSelecting ? 'close' : 'select'}
                label={activeSelecting ? '退出多选' : '多选'}
                active={activeSelecting}
                onPress={() => {
                  setSelecting((v) => !v);
                  setSelectedIds([]);
                }}
              />
            ) : null}
            {canCreate ? (
              <PressableScale
                accessibilityRole="button"
                accessibilityLabel="新建简历技能"
                onPress={openCreate}
                style={[styles.iconBtn, { backgroundColor: colors.action }]}>
                <SymbolView
                  name={{ ios: 'plus', android: 'add' }}
                  size={18}
                  tintColor={colors.actionText}
                  accessible={false}
                />
              </PressableScale>
            ) : null}
          </View>
        }
        refreshing={refreshing}
        onRefresh={() => {
          paging.current = false;
          void load(1, true);
        }}>
        <ThemedText type="small" themeColor="textSecondary">
          共 {total} 项
        </ThemedText>

        {activeSelecting ? (
          <SelectionBar
            selectedCount={selectedIds.length}
            allVisibleSelected={allVisibleSelected}
            busy={batchBusy}
            actions={selectionActions}
            onToggleSelectAll={() =>
              setSelectedIds(allVisibleSelected ? [] : rows.map((row) => row.skillId))
            }
            onExit={() => {
              setSelecting(false);
              setSelectedIds([]);
            }}
          />
        ) : null}

      <SegmentedControl<StatusTab>
        value={statusTab}
        onChange={switchTab}
        options={[
          { value: 'all', label: '全部' },
          { value: '1', label: '展示中' },
          { value: '0', label: '已隐藏' },
        ]}
      />

      <View style={[styles.searchRow, { backgroundColor: colors.surface, borderColor: colors.hairline }]}>
        <TextInput
          value={search}
          onChangeText={setSearch}
          onSubmitEditing={submitSearch}
          returnKeyType="search"
          placeholder="搜索技能名称"
          placeholderTextColor={colors.textMuted}
          style={[styles.searchInput, { color: colors.text }]}
        />
        {search ? (
          <Pressable
            onPress={() => {
              setSearch('');
              if (keyword) {
                resetPaging();
                setKeyword('');
              }
            }}>
            <ThemedText type="small" themeColor="textMuted">
              清除
            </ThemedText>
          </Pressable>
        ) : null}
        <PressableScale onPress={submitSearch} style={[styles.searchBtn, { backgroundColor: colors.backgroundElement }]}>
          <ThemedText type="small">搜索</ThemedText>
        </PressableScale>
      </View>

      {loading && rows.length === 0 ? <ResourceListSkeleton count={4} /> : null}
      {!loading && error ? <ResourceErrorCard message={error.message} onRetry={() => void load(error.page, error.pullRefresh)} /> : null}
      {!loading && !error && rows.length === 0 ? (
        <ResourceEmptyCard icon={{ ios: 'rosette', android: 'workspace_premium' }} title="暂无简历技能" />
      ) : null}

      {rows.length > 0 ? (
        <View style={styles.list}>
          {rows.map((item) => {
            const selected = selectedIds.includes(item.skillId);
            return (
              <PressableScale
                key={item.skillId}
                accessibilityRole="button"
                onPress={() => (activeSelecting ? toggleSelect(item.skillId) : void openDetail(item.skillId))}
                onLongPress={() => {
                  if (!canAnyBatch) return;
                  setSelecting(true);
                  toggleSelect(item.skillId);
                }}
                style={[
                  styles.card,
                  selectionCardStyle(colors, selected),
                  cardShadow(isDark),
                ]}>
                <View style={styles.cardTop}>
                  {activeSelecting ? <SelectionCheckbox selected={selected} /> : null}
                  <View style={styles.cardTitleWrap}>
                    <ThemedText type="smallBold" numberOfLines={1}>
                      {item.name}
                    </ThemedText>
                    <ThemedText type="small" themeColor="textSecondary" numberOfLines={2}>
                      {item.description || '暂无技能描述'}
                    </ThemedText>
                  </View>
                  <AdminBadge
                    label={item.status === 1 ? '展示中' : '已隐藏'}
                    tone={item.status === 1 ? 'success' : 'neutral'}
                    pill
                  />
                </View>
                <View style={styles.cardFooter}>
                  <ThemedText type="small" themeColor="textMuted">
                    排序：{item.sortOrder}
                  </ThemedText>
                  <IconPreview value={item.icon} compact />
                </View>
              </PressableScale>
            );
          })}
        </View>
      ) : null}

      {page < totalPages && !loading ? (
        <ActionButton label="加载更多" variant="secondary" onPress={() => void load(page + 1)} />
      ) : null}

      {detailId ? (
        <BottomSheet title="技能详情" close={() => setDetailId(null)}>
          {detailLoading ? (
            <View style={styles.centerBox}>
              <ActivityIndicator color={colors.text} />
            </View>
          ) : detailError ? (
            <ResourceErrorCard message={detailError} onRetry={() => void openDetail(detailId)} />
          ) : detailData ? (
            <View style={styles.detailBody}>
              <DetailCard>
                <DetailRow label="技能名称" value={detailData.skill.name} />
                <DetailRow label="技能描述" value={detailData.skill.description || '—'} />
                <DetailRow label="图标键 / 地址">
                  <IconPreview value={detailData.skill.icon} showValue />
                </DetailRow>
                <DetailRow label="排序权重" value={detailData.skill.sortOrder} mono />
                <DetailRow label="展示状态">
                  <AdminBadge
                    label={detailData.skill.status === 1 ? '展示中' : '已隐藏'}
                    tone={detailData.skill.status === 1 ? 'success' : 'neutral'}
                    dot
                  />
                </DetailRow>
              </DetailCard>
              <View style={styles.detailActions}>
                {canUpdate ? (
                  <ActionButton label="编辑" onPress={() => openEditFromDetail(detailData)} />
                ) : null}
                {canUpdate ? (
                  <ActionButton
                    label={detailData.skill.status === 1 ? '设为隐藏' : '设为展示'}
                    variant={detailData.skill.status === 1 ? 'warning' : 'success'}
                    onPress={() =>
                      void runBatchStatus([detailData.skill.skillId], detailData.skill.status === 1 ? 0 : 1)
                    }
                    disabled={batchBusy}
                  />
                ) : null}
                {canDelete ? (
                  <ActionButton
                    label="删除简历技能"
                    variant="danger"
                    onPress={() => setConfirmDeleteIds([detailData.skill.skillId])}
                    disabled={batchBusy}
                  />
                ) : null}
              </View>
            </View>
          ) : null}
        </BottomSheet>
      ) : null}

      {editorMode ? (
        <BottomSheet
          title={editorMode === 'create' ? '新建简历技能' : '编辑简历技能'}
          dismissDisabled={saving || uploadingIcon}
          close={() => setEditorMode(null)}>
          <View style={styles.form}>
            <View style={styles.field}>
              <ThemedText type="small" themeColor="textSecondary">
                技能名称 *
              </ThemedText>
              <TextInput
                value={nameInput}
                onChangeText={setNameInput}
                editable={!saving}
                maxLength={64}
                placeholder="例如：TypeScript / Java"
                placeholderTextColor={colors.textMuted}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            <View style={styles.field}>
              <ThemedText type="small" themeColor="textSecondary">
                技能描述
              </ThemedText>
              <TextInput
                value={descInput}
                onChangeText={setDescInput}
                editable={!saving}
                maxLength={500}
                multiline
                placeholder="熟练度或应用场景"
                placeholderTextColor={colors.textMuted}
                style={[
                  styles.input,
                  styles.multiline,
                  { color: colors.text, borderColor: colors.border, backgroundColor: colors.background },
                ]}
              />
            </View>
            <View style={styles.field}>
              <View style={styles.labelActionRow}>
                <ThemedText type="small" themeColor="textSecondary">
                  图标键或图片地址
                </ThemedText>
                {canUpload ? (
                  <Pressable onPress={() => void pickAndUploadIcon()} disabled={uploadingIcon || saving}>
                    <ThemedText type="small" style={{ color: colors.text }}>
                      {uploadingIcon ? '上传中…' : '上传图标'}
                    </ThemedText>
                  </Pressable>
                ) : null}
              </View>
              <FileUploadProgress progress={progress} />
              <IconPreview value={iconInput} />
              <TextInput
                value={iconInput}
                onChangeText={setIconInput}
                editable={!saving && !uploadingIcon}
                maxLength={2048}
                autoCapitalize="none"
                placeholder="图标键名或展示图 URL"
                placeholderTextColor={colors.textMuted}
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            <View style={styles.field}>
              <ThemedText type="small" themeColor="textSecondary">
                排序
              </ThemedText>
              <TextInput
                value={sortInput}
                onChangeText={setSortInput}
                editable={!saving}
                keyboardType="numbers-and-punctuation"
                style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
              />
            </View>
            <View style={[styles.switchRow, { borderColor: colors.hairline }]}>
              <ThemedText type="smallBold">展示技能</ThemedText>
              <ElasticSwitch
                value={statusInput === 1}
                onValueChange={(next) => setStatusInput(next ? 1 : 0)}
                disabled={saving}
                accessibilityLabel="展示技能"
              />
            </View>

            {formError ? (
              <ThemedText type="small" style={{ color: colors.danger }}>
                {formError}
              </ThemedText>
            ) : null}

            {formConflict ? (
              <View style={styles.conflictActions}>
                <ActionButton
                  label="读取最新并保留输入"
                  variant="secondary"
                  onPress={() => void reloadEditVersion(true)}
                  disabled={saving}
                />
                <ActionButton
                  label="放弃修改并重置"
                  variant="ghost"
                  onPress={() => void reloadEditVersion(false)}
                  disabled={saving}
                />
              </View>
            ) : null}

            <ActionButton
              label={saving ? '保存中…' : '保存简历技能'}
              onPress={() => void submitEditor()}
              disabled={saving || uploadingIcon}
            />
          </View>
        </BottomSheet>
      ) : null}

      {confirmDeleteIds ? (
        <BottomSheet
          title="确认删除简历技能"
          compact
          dismissDisabled={batchBusy}
          close={() => setConfirmDeleteIds(null)}>
          <View style={styles.confirmBox}>
            <ThemedText type="small" themeColor="textSecondary">
              确认删除已选中的 {confirmDeleteIds.length} 项简历技能？删除后不可恢复。
            </ThemedText>
            <ActionButton
              label={batchBusy ? '删除中…' : `确认删除（${confirmDeleteIds.length} 项）`}
              variant="danger"
              onPress={() => void executeDelete(confirmDeleteIds)}
              disabled={batchBusy}
            />
          </View>
        </BottomSheet>
      ) : null}

      {orderOpen && generation ? (
        <ManualOrderSheet
          title="调整简历技能顺序"
          generation={generation}
          loadOrder={readSkillSortOrder}
          saveOrder={saveSkillSortOrder}
          onSessionEnded={() => {
            setOrderOpen(false);
            void restore();
          }}
          close={() => setOrderOpen(false)}
          onSaved={() => {
            setOrderOpen(false);
            setNotice({ text: '简历技能顺序已保存', tone: 'success' });
            resetPaging();
            void load(1);
          }}
        />
      ) : null}
      </AdminScreen>
      <ToastPill message={notice?.text} tone={notice?.tone} />
    </>
  );
}

const styles = StyleSheet.create({
  backBtn: { width: 40, height: 40, alignItems: 'center', justifyContent: 'center', borderRadius: Radii.control },
  headerActions: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  iconBtn: { width: 48, height: 48, borderRadius: Radii.control, alignItems: 'center', justifyContent: 'center' },
  searchRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
    borderWidth: 1,
    borderRadius: Radii.control,
    paddingHorizontal: 12,
    paddingVertical: 6,
  },
  searchInput: { flex: 1, fontSize: 15, paddingVertical: 6 },
  searchBtn: { paddingHorizontal: 12, paddingVertical: 6, borderRadius: Radii.control },
  list: { gap: 10 },
  card: { borderRadius: Radii.card, borderWidth: 1, padding: 14, gap: 8 },
  cardTop: { flexDirection: 'row', alignItems: 'flex-start', justifyContent: 'space-between', gap: 10 },
  cardTitleWrap: { flex: 1, gap: 2 },
  cardFooter: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 8 },
  centerBox: { paddingVertical: 28, alignItems: 'center' },
  detailBody: { gap: 12, paddingBottom: 16 },
  detailActions: { gap: 8, marginTop: 8 },
  form: { gap: 14, paddingBottom: 16 },
  field: { gap: 6 },
  labelActionRow: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  input: { borderWidth: 1, borderRadius: Radii.control, paddingHorizontal: 12, paddingVertical: 10, fontSize: 15 },
  multiline: { minHeight: 84, textAlignVertical: 'top' },
  switchRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    borderWidth: 1,
    borderRadius: Radii.control,
    padding: 12,
  },
  conflictActions: { gap: 8 },
  confirmBox: { gap: 14, paddingBottom: 12 },
});
