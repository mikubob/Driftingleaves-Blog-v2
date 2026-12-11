
import { DropdownMenu, DropdownMenuItem, Host, RNHostView, Text } from '@expo/ui/jetpack-compose';
import { router } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useState, type ReactNode } from 'react';
import { StyleSheet, View } from 'react-native';

import {
  readMenuOrder, readOperationLogTypes, readSystemList, readSystemPage, saveMenuOrder, submitSystemBatch, type SystemMenu,
  type SystemRecord, type SystemResource,
} from '@/api/system';
import { AdminScreen } from '@/components/admin-screen';
import { AdminBadge, type BadgeTone } from '@/components/admin-badge';
import { BottomSheet } from '@/components/bottom-sheet';
import { ManualOrderSheet } from '@/components/manual-order-sheet';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ResourceEmptyCard } from '@/components/resource-state-view';
import { SelectionBar, SelectionCheckbox, selectionCardStyle, type SelectionAction } from '@/components/selection-bar';
import { ThemedText } from '@/components/themed-text';
import { ToolbarButton } from '@/components/toolbar-button';
import { ToastPill, type ToastTone } from '@/components/toast-pill';
import { DASHBOARD_HREF } from '@/constants/routes';
import { cardShadow, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { flattenMenus } from '@/session/navigation';
import { hasAllScope, hasPermission, useSession, type Account } from '@/session/session';
import { MenuTree } from './menu-tree';
import { SystemDetail, SystemEditor } from './system-detail';
import { Actions, LoadState, Panel, recordText, toggleId, useSystemAction, useSystemRead,
  type Values } from './system-controls';
import { SystemFilterDrawer } from './system-filter-drawer';
import { formatLogOperationType, resources } from './system-resources';

type BatchAction = 'enable' | 'disable' | 'delete';
type Sheet =
  | { type: 'filters' }
  | { type: 'create'; parentId: string | null; parentMenuType?: string }
  | { type: 'order'; parentId: string | null }
  | { type: 'detail'; id: string };

const labels = { enable: '启用', disable: '禁用', delete: '删除' };
const menuTypes: Record<string, { label: string; tone: BadgeTone }> = {
  D: { label: '目录', tone: 'info' },
  M: { label: '页面', tone: 'private' },
  B: { label: '按钮', tone: 'neutral' },
};

/** 系统管理通用列表页面，统一承接用户、角色、权限、菜单和操作日志的查询、筛选、批处理与抽屉编辑。 */
export default function SystemScreen({ resource, account, title }: { resource: SystemResource; account: Account; title: string }) {
  const colors = useTheme();
  const isDark = colors.isDark;
  const { generation } = account;
  const { restore, revalidateAccount } = useSession();
  const spec = resources[resource];
  const [page, setPage] = useState(1);
  const [filters, setFilters] = useState<Values>({});
  const [selection, setSelection] = useState<string[] | null>(null);
  const [sheet, setSheet] = useState<Sheet | null>(null);
  const [confirmBatch, setConfirmBatch] = useState<{
    action: BatchAction;
    ids: readonly string[];
    label: string;
    warning?: string;
  } | null>(null);
  const [toast, setToast] = useState<{ text: string; tone: ToastTone }>();
  const [menuActionsId, setMenuActionsId] = useState<string | null>(null);

  const showToast = useCallback((text: string, tone: ToastTone = 'success') => {
    setToast({ text, tone });
  }, []);
  const action = useSystemAction(showToast);

  useEffect(() => {
    if (!toast) return;
    const timer = setTimeout(() => setToast(undefined), 3200);
    return () => clearTimeout(timer);
  }, [toast]);
  const canCreate = resource !== 'operation-logs' && hasPermission(account, spec.permission + ':create');
  const canUpdate = resource !== 'operation-logs' && hasPermission(account, spec.permission + ':update');
  const canDelete = resource === 'operation-logs'
    ? hasAllScope(account, 'sys:log:delete')
    : hasPermission(account, spec.permission + ':delete');
  const load = useCallback(async () => {
    if (resource === 'menus') {
      const tree = await readSystemList<SystemMenu>(generation, '/menus');
      return { tree, records: flattenMenus(tree).map((node): SystemRecord => ({ ...node })), totalPages: '1' };
    }
    return { tree: null, ...await readSystemPage(generation, resource, page, filters) };
  }, [filters, generation, page, resource]);
  const result = useSystemRead(load);
  const loadOperationTypes = useCallback(async () => {
    if (resource !== 'operation-logs') return [];
    return readOperationLogTypes(generation);
  }, [generation, resource]);
  const operationTypes = useSystemRead(loadOperationTypes);
  const close = () => setSheet(null);
  const saved = (message?: string) => {
    setSheet(null);
    result.reload();
    if (message) showToast(message, 'success');
  };

  const items = result.data?.records ?? [];
  const visibleIds = items.map((item) => recordText(item[spec.id]));
  const allSelected = visibleIds.length > 0 && visibleIds.every((id) => selection?.includes(id));
  const deleteLabel = resource === 'operation-logs' ? '清理' : '删除';
  /** 打开底部确认抽屉并在确认后执行批量启用、禁用或删除；删空当前页时自动回退上一页。 */
  function confirm(batchAction: BatchAction, ids: readonly string[]) {
    const label = batchAction === 'delete' ? deleteLabel : labels[batchAction];
    let warning: string | undefined;
    if (resource === 'users' && (batchAction === 'disable' || batchAction === 'delete')) {
      warning = '该用户的有效会话将被撤销；系统最后一位有效管理员不可禁用或删除。';
    } else if (resource === 'roles' && batchAction === 'delete') {
      warning = '内置角色及已分配给用户的角色不可删除。';
    } else if (resource === 'menus' && batchAction === 'delete') {
      warning = '存在子节点的菜单不可删除，请先删除其子节点。';
    }
    setConfirmBatch({ action: batchAction, ids, label, warning });
  }

  function executeConfirmedBatch() {
    if (!confirmBatch) return;
    const { action: batchAction, ids, label } = confirmBatch;
    setConfirmBatch(null);
    void action.run(async () => {
      // 1. 提交批量操作并退出多选态。
      await submitSystemBatch(generation, resource, ids, batchAction);
      setSelection(null);

      // 2. 删除整页最后一批记录时回退上一页，否则刷新当前页。
      if (batchAction === 'delete' && ids.length === items.length && page > 1) {
        setPage(page - 1);
      } else {
        result.reload();
      }

      // 3. 变更非日志资源后同步刷新当前账号权限。
      if (resource !== 'operation-logs') await revalidateAccount();
      setToast({ text: `${label}成功`, tone: batchAction === 'delete' ? 'warning' : 'success' });
    });
  }

  const selectionActions: SelectionAction[] = [];
  if (canUpdate) {
    selectionActions.push(
      { key: 'enable', label: '启用', variant: 'success', onPress: () => confirm('enable', selection ?? []) },
      { key: 'disable', label: '禁用', variant: 'warning', onPress: () => confirm('disable', selection ?? []) },
    );
  }
  if (canDelete) {
    selectionActions.push({ key: 'delete', label: deleteLabel, variant: 'danger', onPress: () => confirm('delete', selection ?? []) });
  }

  /** 按普通模式或多选模式渲染单条系统记录行。 */
  function renderRow(item: SystemRecord) {
    const id = recordText(item[spec.id]);
    const isLog = resource === 'operation-logs';
    const rawName = recordText(item[spec.name]) || recordText(item[spec.caption]);
    const name = isLog ? formatLogOperationType(rawName, operationTypes.data) : rawName;
    const status = isLog ? (item.result === 1 ? '成功' : '失败') : (item.status === 1 ? '启用' : '禁用');
    const caption = recordText(item[spec.caption]);
    const statusTone: BadgeTone = item.result === 1 || item.status === 1 ? 'success' : isLog ? 'danger' : 'neutral';
    if (selection) {
      const selected = selection.includes(id);
      return (
        <PressableScale
          accessibilityRole="checkbox"
          accessibilityState={{ checked: selected, disabled: action.busy }}
          accessibilityLabel={name}
          disabled={action.busy}
          onPress={() => setSelection((current) => (current ? toggleId(current, id) : null))}
          style={[styles.selectCard, selectionCardStyle(colors, selected), cardShadow(isDark)]}>
          <View style={styles.recordHeader}>
            <SelectionCheckbox selected={selected} disabled={action.busy} />
            <ThemedText type="heading" style={styles.grow} numberOfLines={1}>
              {name}
            </ThemedText>
            <AdminBadge label={status} dot tone={statusTone} />
          </View>
          {!!caption && (
            <ThemedText type="code" themeColor="textSecondary" numberOfLines={1}>
              {caption}
            </ThemedText>
          )}
        </PressableScale>
      );
    }
    return (
      <PressableScale
        accessibilityRole="button"
        accessibilityLabel={name}
        onPress={() => setSheet({ type: 'detail', id })}
        onLongPress={() => {
          if (selectionActions.length === 0 || action.busy) return;
          setSelection([id]);
        }}>
        <Panel>
          <View style={styles.recordHeader}>
            <ThemedText type="heading" style={styles.grow}>{name}</ThemedText>
            <AdminBadge label={status} dot tone={statusTone} />
          </View>
          <ThemedText type="code" themeColor="textSecondary">{caption}</ThemedText>
          {isLog && !!recordText(item.operationTime) && (
            <ThemedText type="caption" themeColor="textSecondary">
              {new Date(recordText(item.operationTime)).toLocaleString('zh-CN', { hour12: false })}
            </ThemedText>
          )}
          <Actions>
            <ActionButton label="详情" accessibilityLabel={`${name}详情`} variant="secondary"
              onPress={() => setSheet({ type: 'detail', id })} />
            {canUpdate && <ActionButton label={item.status === 1 ? '禁用' : '启用'} variant={item.status === 1 ? 'warning' : 'success'} disabled={action.busy}
              onPress={() => confirm(item.status === 1 ? 'disable' : 'enable', [id])} />}
            {canDelete && <ActionButton label={deleteLabel} variant="danger" disabled={action.busy}
              onPress={() => confirm('delete', [id])} />}
          </Actions>
        </Panel>
      </PressableScale>
    );
  }

  /** 用菜单类型和状态标记节点，节点操作集中在原生菜单里。 */
  function renderMenu(node: SystemMenu, disclosure: ReactNode) {
    const id = node.menuId;
    const name = node.menuName || node.menuCode;
    const details = () => setSheet({ type: 'detail', id });
    if (selection) {
      return (
        <View style={styles.recordHeader}>
          {disclosure}
          <View style={styles.grow}>{renderRow(node)}</View>
        </View>
      );
    }
    const kind = menuTypes[node.menuType];
    const enabled = node.status === 1;
    const options: { label: string; color: string; run: () => void }[] = [
      { label: '详情', color: colors.info, run: details },
    ];
    if (node.menuType !== 'B') {
      if (canCreate) {
        options.push({
          label: '新建子节点',
          color: colors.info,
          run: () => setSheet({ type: 'create', parentId: id, parentMenuType: node.menuType }),
        });
      }
      if (canUpdate && node.children?.length) {
        options.push({ label: '子节点排序', color: colors.info, run: () => setSheet({ type: 'order', parentId: id }) });
      }
    }
    if (canUpdate) {
      options.push({
        label: enabled ? '禁用' : '启用',
        color: enabled ? colors.comment : colors.success,
        run: () => confirm(enabled ? 'disable' : 'enable', [id]),
      });
    }
    if (canDelete) options.push({ label: '删除', color: colors.danger, run: () => confirm('delete', [id]) });
    return (
      <View style={[styles.menuRow, { backgroundColor: colors.surface, borderColor: colors.border }]}>
        {disclosure}
        <PressableScale
          accessibilityRole="button"
          accessibilityLabel={`${name}详情`}
          onPress={details}
          onLongPress={() => {
            if (selectionActions.length === 0 || action.busy) return;
            setSelection([id]);
          }}
          style={styles.menuTitle}>
          <ThemedText type="heading" numberOfLines={2}>{name}</ThemedText>
          <ThemedText type="code" themeColor="textSecondary" numberOfLines={1}>{node.menuCode}</ThemedText>
          <View style={styles.badges}>
            {kind && <AdminBadge label={kind.label} tone={kind.tone} />}
            <AdminBadge label={enabled ? '启用' : '禁用'} tone={enabled ? 'success' : 'neutral'} dot />
            {node.menuType !== 'B' && node.isVisible === 0 && <AdminBadge label="隐藏" tone="pending" />}
          </View>
        </PressableScale>
        {options.length > 1 && (
          <Host matchContents colorScheme={isDark ? 'dark' : 'light'}>
            <DropdownMenu
              expanded={menuActionsId === id}
              onDismissRequest={() => setMenuActionsId(null)}
              color={colors.surface}
              cornerRadius={Radii.control}>
              <DropdownMenu.Trigger>
                <RNHostView matchContents>
                  <ToolbarButton icon="more" label="更多操作" disabled={action.busy} onPress={() => setMenuActionsId(id)} />
                </RNHostView>
              </DropdownMenu.Trigger>
              <DropdownMenu.Items>
                {options.map((option) => (
                  <DropdownMenuItem key={option.label} elementColors={{ textColor: option.color }} onClick={() => {
                    setMenuActionsId(null);
                    option.run();
                  }}>
                    <DropdownMenuItem.Text><Text>{option.label}</Text></DropdownMenuItem.Text>
                  </DropdownMenuItem>
                ))}
              </DropdownMenu.Items>
            </DropdownMenu>
          </Host>
        )}
      </View>
    );
  }

  const orderParent = sheet?.type === 'order' ? sheet.parentId : null;
  const loadOrder = useCallback((generation: string) => readMenuOrder(generation, orderParent), [orderParent]);
  const saveOrder = useCallback((generation: string, ids: string[], revision: string) =>
    saveMenuOrder(generation, orderParent, ids, revision), [orderParent]);

  /** 应用筛选条件并重置页码与多选态，同时关闭筛选抽屉。 */
  function applyFilters(next: Values) {
    setFilters(next);
    setPage(1);
    setSelection(null);
    close();
  }

  return (
    <>
    <AdminScreen title={title} leading={
      <PressableScale accessibilityRole="button" accessibilityLabel="返回" style={styles.back}
        onPress={() => router.canGoBack() ? router.back() : router.replace(DASHBOARD_HREF)}>
        <SymbolView name={{ ios: 'chevron.left', android: 'arrow_back' }} size={21} tintColor={colors.text} accessible={false} />
      </PressableScale>
    }>
      <Actions>
        {spec.filters.length > 0 && <ToolbarButton icon="filter" label="筛选条件" active={Object.values(filters).some(Boolean)}
          disabled={action.busy} onPress={() => setSheet({ type: 'filters' })} />}
        {canCreate && <ActionButton label="新建" disabled={action.busy} onPress={() => setSheet({ type: 'create', parentId: null })} />}
        {resource === 'menus' && canUpdate && <ToolbarButton icon="sort" label="根节点排序" disabled={action.busy}
          onPress={() => setSheet({ type: 'order', parentId: null })} />}
        {!selection && selectionActions.length > 0 && visibleIds.length > 0 && (
          <ToolbarButton icon="select" label="多选" disabled={action.busy} onPress={() => setSelection([])} />
        )}
        <ToolbarButton icon="refresh" label="刷新" disabled={action.busy} onPress={() => {
          setSelection(null);
          result.reload();
          void revalidateAccount();
        }} />
      </Actions>
      {selection && selectionActions.length > 0 && (
        <SelectionBar selectedCount={selection.length} allVisibleSelected={allSelected} busy={action.busy}
          onToggleSelectAll={() => setSelection(allSelected ? [] : visibleIds)}
          onClear={() => setSelection([])}
          onExit={() => setSelection(null)}
          actions={selectionActions} />
      )}
      {!result.data && <LoadState {...result} />}
      {result.data && items.length === 0 && (
        <ResourceEmptyCard icon={{ ios: 'tray', android: 'inbox' }} title="暂无记录" />
      )}
      {result.data?.tree ? (
        <MenuTree nodes={result.data.tree} renderRow={renderMenu} />
      ) : items.map((item) => <View key={recordText(item[spec.id])}>{renderRow(item)}</View>)}
      {result.data && (page > 1 || Number(result.data.totalPages) > 1) && (
        <Actions>
          <ActionButton label="上一页" variant="secondary" disabled={action.busy || page <= 1}
            onPress={() => { setSelection(null); setPage(page - 1); }} />
          <ThemedText type="small">第 {page} 页 · 共 {result.data.totalPages} 页</ThemedText>
          <ActionButton label="下一页" variant="secondary" disabled={action.busy || page >= Number(result.data.totalPages)}
            onPress={() => { setSelection(null); setPage(page + 1); }} />
        </Actions>
      )}
      {sheet?.type === 'filters' && (
        <SystemFilterDrawer resource={resource} generation={generation} filters={filters}
          canReadRoles={hasPermission(account, 'sys:role:query')} operationTypes={operationTypes}
          close={close} apply={applyFilters} />
      )}
      {sheet?.type === 'create' && canCreate && (
        <BottomSheet
          title="新建"
          dismissDisabled={action.busy}
          close={close}
          toast={toast ? { message: toast.text, tone: toast.tone } : undefined}>
          <SystemEditor
            {...{ account, resource }}
            onSaved={saved}
            onToast={showToast}
            parentId={sheet.parentId}
            parentMenuType={sheet.parentMenuType}
            menuTree={result.data?.tree ?? undefined}
          />
        </BottomSheet>
      )}
      {sheet?.type === 'detail' && (
        <BottomSheet
          title="详情"
          dismissDisabled={action.busy}
          close={close}
          toast={toast ? { message: toast.text, tone: toast.tone } : undefined}>
          <SystemDetail {...{ account, resource }} id={sheet.id} onSaved={saved} onToast={showToast}
            menuTree={result.data?.tree ?? undefined} operationTypes={operationTypes.data} />
        </BottomSheet>
      )}
      {sheet?.type === 'order' && canUpdate && (
        <ManualOrderSheet {...{ generation, loadOrder, saveOrder, close }} onSessionEnded={() => void restore()}
          onSaved={() => { saved('排序已保存'); void revalidateAccount(); }} />
      )}
      {confirmBatch && (
        <BottomSheet title={`${confirmBatch.label} ${confirmBatch.ids.length} 条记录？`} compact close={() => setConfirmBatch(null)}>
          {confirmBatch.warning ? (
            <View
              style={[
                styles.warnBox,
                {
                  backgroundColor: confirmBatch.action === 'delete' ? colors.dangerSoft : colors.commentSoft,
                  borderColor: confirmBatch.action === 'delete' ? colors.dangerBorder : colors.commentBorder,
                },
              ]}>
              <ThemedText type="small" themeColor={confirmBatch.action === 'delete' ? 'danger' : 'comment'}>
                {confirmBatch.warning}
              </ThemedText>
            </View>
          ) : (
            <ThemedText type="small" themeColor="textSecondary">
              确认对选中的 {confirmBatch.ids.length} 条记录执行「{confirmBatch.label}」操作？
            </ThemedText>
          )}
          <View style={styles.confirmActions}>
            <ActionButton
              label="取消"
              variant="secondary"
              onPress={() => setConfirmBatch(null)}
              style={styles.grow}
            />
            <ActionButton
              label={`确认${confirmBatch.label}`}
              variant={
                confirmBatch.action === 'delete'
                  ? 'danger'
                  : confirmBatch.action === 'disable'
                    ? 'warning'
                    : 'success'
              }
              onPress={executeConfirmedBatch}
              style={styles.grow}
            />
          </View>
        </BottomSheet>
      )}
    </AdminScreen>
    <ToastPill message={toast?.text} tone={toast?.tone} />
    </>
  );
}

const styles = StyleSheet.create({
  back: { width: 48, height: 48, alignItems: 'center', justifyContent: 'center' },
  recordHeader: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  selectCard: { borderRadius: Radii.card, padding: 14, gap: 8 },
  grow: { flex: 1, minWidth: 0 },
  warnBox: { borderRadius: Radii.control, borderWidth: 1, padding: 12 },
  confirmActions: { flexDirection: 'row', gap: 10 },
  menuRow: {
    flexDirection: 'row',
    alignItems: 'center',
    paddingRight: 4,
    borderRadius: Radii.control,
    borderWidth: StyleSheet.hairlineWidth,
  },
  menuTitle: { flex: 1, minWidth: 0, paddingVertical: 10, gap: 4 },
  badges: { flexDirection: 'row', flexWrap: 'wrap', gap: 4, paddingTop: 2 },
});
