
import { useCallback, useState } from 'react';
import { StyleSheet, View } from 'react-native';

import {
  readGrantIds, readSystemDetail, readSystemDictionary, readSystemList, systemRequest, type MobileDevice, type SystemMenu,
  type SystemRecord,
} from '@/api/system';
import { BottomSheet } from '@/components/bottom-sheet';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { SelectionCheckbox } from '@/components/selection-bar';
import { ThemedText } from '@/components/themed-text';
import { useSession } from '@/session/session';
import { MenuTree } from './menu-tree';
import {
  Actions, Fields, formatLocalTime, LoadState, Panel, recordText, toggleId, useSystemAction, useSystemRead,
  type ToastHandler,
} from './system-controls';

const menuTypeText: Record<string, string> = { D: '目录', M: '页面', B: '按钮' };

type AccessProps = { generation: string; id: string; onSaved: (message?: string) => void; onToast?: ToastHandler };

/** 权限、角色或菜单项的多选复选行组件。 */
export function AccessChoice({
  label, caption, selected, disabled, onPress,
}: {
  label: string; caption?: string; selected: boolean; disabled?: boolean; onPress: () => void;
}) {
  return (
    <PressableScale accessibilityRole="checkbox" accessibilityState={{ checked: selected, disabled }}
      accessibilityLabel={label} disabled={disabled} onPress={onPress} style={styles.choice}>
      <SelectionCheckbox selected={selected} disabled={disabled} />
      <View style={styles.choiceText}>
        <ThemedText>{label}</ThemedText>
        {!!caption && <ThemedText type="caption" themeColor="textSecondary">{caption}</ThemedText>}
      </View>
    </PressableScale>
  );
}

/** 加载用户当前角色与全量角色字典，渲染角色分配面板。 */
export function UserRoles({ generation, id, onSaved, onToast }: AccessProps) {
  const read = useCallback(async () => {
    const [detail, dictionary] = await Promise.all([
      readSystemDetail(generation, 'users', id),
      readSystemDictionary(generation, 'roles'),
    ]);
    return { roleIds: readGrantIds(detail.data.roleIds), revision: detail.revision, dictionary };
  }, [generation, id]);
  const result = useSystemRead(read);
  if (!result.data) return <LoadState {...result} />;
  return <UserRolesForm key={result.data.revision ?? 'none'} {...{ generation, id, onSaved, onToast }} detail={result.data} reload={result.reload} />;
}

type AssignmentDetail = { revision?: string; dictionary: SystemRecord[] };

/** 用户角色分配表单，支持勾选可用角色并携带版本号提交。 */
function UserRolesForm({
  generation, id, onSaved, onToast, detail, reload,
}: AccessProps & { detail: AssignmentDetail & { roleIds: string[] }; reload: () => void }) {
  const [roleIds, setRoleIds] = useState(detail.roleIds);
  const { revalidateAccount } = useSession();
  const action = useSystemAction(onToast);
  /** 提交用户角色分配，并重新校验当前账号权限。 */
  function save() {
    void action.run(async () => {
      // 1. 携带详情版本号全量提交角色 ID 列表。
      await systemRequest(generation, 'PUT', `/users/${id}/roles`, { roleIds }, detail.revision);
      // 2. 刷新当前会话权限并通知外层更新。
      await revalidateAccount();
      onSaved('角色分配已保存');
    });
  }
  return (
    <Panel>
      <ThemedText type="heading">分配角色</ThemedText>
      {detail.dictionary.map((role) => {
        const roleId = recordText(role.roleId);
        const selected = roleIds.includes(roleId);
        return (
          <AccessChoice key={roleId} label={recordText(role.roleName)}
            caption={`${role.roleCode}${role.status === 0 ? ' · 已禁用' : ''}`}
            selected={selected} disabled={action.busy || (role.status === 0 && !selected)}
            onPress={() => setRoleIds((current) => toggleId(current, roleId))} />
        );
      })}
      {action.failed && <ActionButton label="重新读取角色" variant="secondary" onPress={reload} disabled={action.busy} />}
      <ActionButton label="保存角色" onPress={save} loading={action.busy} />
    </Panel>
  );
}

/** 并行加载角色详情、权限字典和菜单树，渲染角色授权面板。 */
export function RoleGrants({ generation, id, onSaved, onToast }: AccessProps) {
  const read = useCallback(async () => {
    const [detail, dictionary, menus] = await Promise.all([
      readSystemDetail(generation, 'roles', id),
      readSystemDictionary(generation, 'permissions'),
      readSystemList<SystemMenu>(generation, '/menus'),
    ]);
    return {
      revision: detail.revision,
      permissionIds: readGrantIds(detail.data.permissionIds),
      menuIds: readGrantIds(detail.data.menuIds),
      dataScope: detail.data.dataScope,
      dictionary,
      menus,
    };
  }, [generation, id]);
  const result = useSystemRead(read);
  if (!result.data) return <LoadState {...result} />;
  return <RoleGrantsForm key={result.data.revision ?? 'none'} {...{ generation, id, onSaved, onToast }} detail={result.data} reload={result.reload} />;
}

/** 角色授权表单，支持在菜单树和权限字典之间切换勾选并保存。 */
function RoleGrantsForm({
  generation, id, onSaved, onToast, detail, reload,
}: AccessProps & { detail: AssignmentDetail & { permissionIds: string[]; menuIds: string[]; dataScope: unknown; menus: SystemMenu[] }; reload: () => void }) {
  const [permissionIds, setPermissionIds] = useState(detail.permissionIds);
  const [menuIds, setMenuIds] = useState(detail.menuIds);
  const [showDictionary, setShowDictionary] = useState(false);
  const [keyword, setKeyword] = useState('');
  const { revalidateAccount } = useSession();
  const action = useSystemAction(onToast);
  /** 提交角色的权限与菜单授权，并重新校验当前账号权限。 */
  function save() {
    void action.run(async () => {
      // 1. 携带版本号提交权限 ID 与菜单 ID 集合。
      await systemRequest(generation, 'PUT', `/roles/${id}/grants`, { permissionIds, menuIds }, detail.revision);
      // 2. 刷新当前会话权限并触发外层刷新。
      await revalidateAccount();
      onSaved('角色授权已更新');
    });
  }

  return (
    <Panel>
      <ThemedText type="heading">配置授权</ThemedText>
      <ThemedText type="small">数据范围  {detail.dataScope === 'ALL' ? '全部（ALL）' : '本人（SELF）'}</ThemedText>
      <Actions>
        <ActionButton label={`菜单 · 已选 ${menuIds.length}`} variant={showDictionary ? 'secondary' : 'primary'}
          onPress={() => setShowDictionary(false)} />
        <ActionButton label={`权限 · 已选 ${permissionIds.length}`} variant={showDictionary ? 'primary' : 'secondary'}
          onPress={() => setShowDictionary(true)} />
        <ActionButton label="保存授权" onPress={save} loading={action.busy} />
      </Actions>
      {action.failed && <ActionButton label="重新读取授权" variant="secondary" onPress={reload} disabled={action.busy} />}
      {!showDictionary && <MenuTree nodes={detail.menus} renderRow={(node, disclosure) => {
        const selected = menuIds.includes(node.menuId);
        const typeLabel = menuTypeText[node.menuType] ?? node.menuType;
        const caption = [typeLabel, node.menuCode, node.status === 0 ? '已禁用' : ''].filter(Boolean).join(' · ');
        return (
          <View style={styles.treeRow}>
            {disclosure}
            <View style={styles.choiceText}>
              <AccessChoice label={node.menuName ?? node.menuCode}
                caption={caption} selected={selected}
                disabled={action.busy || (node.status === 0 && !selected)}
                onPress={() => setMenuIds((current) => toggleId(current, node.menuId))} />
            </View>
          </View>
        );
      }} />}
      {showDictionary && (
        <Fields fields={[{ key: 'keyword', label: '筛选权限' }]} values={{ keyword }} onChange={(_, value) => setKeyword(value)} />
      )}
      {showDictionary && detail.dictionary.filter((permission) => (
        [permission.permissionName, permission.permissionCode].some((value) =>
          recordText(value).toLowerCase().includes(keyword.trim().toLowerCase()),
        )
      )).map((permission) => {
        const permissionId = recordText(permission.permissionId);
        const selected = permissionIds.includes(permissionId);
        return (
          <AccessChoice key={permissionId} label={recordText(permission.permissionName)}
            caption={`${permission.permissionCode}${permission.status === 0 ? ' · 已禁用' : ''}`} selected={selected}
            disabled={action.busy || (permission.status === 0 && !selected)}
            onPress={() => setPermissionIds((current) => toggleId(current, permissionId))} />
        );
      })}
    </Panel>
  );
}

/** 用户手机会话管理面板，支持查看有效会话以及撤销单台设备或全部会话。 */
export function UserDevices({ generation, id, onToast }: Pick<AccessProps, 'generation' | 'id' | 'onToast'>) {
  const { revalidateAccount, state } = useSession();
  const path = `/users/${id}/mobile-sessions`;
  const load = useCallback(() => readSystemList<MobileDevice>(generation, path), [generation, path]);
  const result = useSystemRead(load);
  const action = useSystemAction(onToast);
  const [confirmation, setConfirmation] = useState<{ sessionId?: string } | null>(null);

  /** 撤销指定手机会话或全部会话，操作自己的账号时重新校验登录状态。 */
  function revoke(sessionId?: string) {
    setConfirmation(null);
    void action.run(async () => {
      await systemRequest(generation, 'DELETE', sessionId ? `${path}/${sessionId}` : `/users/${id}/sessions`);
      result.reload();
      if (state.phase === 'ready' && state.account.user.userId === id) {
        await revalidateAccount('会话已撤销，请重新登录');
      }
    }, '会话已撤销');
  }
  return (
    <Panel>
      <ThemedText type="heading">手机会话</ThemedText>
      {!result.data && <LoadState {...result} />}
      {result.data?.length === 0 && <ThemedText type="small">没有有效手机会话</ThemedText>}
      {result.data?.map((device) => (
        <View key={device.sessionId} style={styles.device}>
          <ThemedText type="smallBold">会话 · {device.sessionId.slice(-8)}</ThemedText>
          <ThemedText type="small">登录 {formatLocalTime(device.authenticatedAt) || '—'}</ThemedText>
          <ThemedText type="small">到期 {formatLocalTime(device.expiresAt) || '—'}</ThemedText>
          <ActionButton label="撤销此设备" variant="secondary" disabled={action.busy}
            onPress={() => setConfirmation({ sessionId: device.sessionId })} />
        </View>
      ))}
      <Actions>
        <ActionButton label="刷新会话" variant="secondary" disabled={action.busy} onPress={result.reload} />
        <ActionButton label="撤销全部会话" variant="danger" disabled={action.busy || !result.data}
          onPress={() => setConfirmation({})} />
      </Actions>
      {confirmation && (
        <BottomSheet hideCloseButton compact title={confirmation.sessionId ? '撤销此设备' : '撤销全部会话'}
          close={() => setConfirmation(null)} footer={
            <Actions>
              <ActionButton label="取消" variant="secondary" onPress={() => setConfirmation(null)} />
              <ActionButton label="撤销" variant="danger" onPress={() => revoke(confirmation.sessionId)} />
            </Actions>
          }>
          <ThemedText>{confirmation.sessionId ? '这台设备需要重新登录。' : '该账号在手机、管理端和博客的所有会话都将退出。'}</ThemedText>
        </BottomSheet>
      )}
    </Panel>
  );
}

const styles = StyleSheet.create({
  treeRow: { flexDirection: 'row', alignItems: 'center', gap: 4 },
  choice: { flexDirection: 'row', alignItems: 'center', gap: 10, minHeight: 48, paddingVertical: 6 },
  choiceText: { flex: 1 },
  device: { gap: 5 },
});
