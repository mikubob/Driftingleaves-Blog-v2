
import { useCallback, useState } from 'react';


import { readSystemDetail, submitSystemBatch, systemRequest, type SystemRecord, type SystemResource } from '@/api/system';
import { AdminBadge } from '@/components/admin-badge';
import { ActionButton } from '@/components/pressable-scale';
import { DetailCard, DetailRow } from '@/components/detail-card';
import { hasPermission, useSession, type Account } from '@/session/session';
import { RoleGrants, UserDevices, UserRoles } from './system-access';
import {
  Actions, EmailVerification, Fields, fieldsFromRecord, formatLocalTime, LoadState, Panel, recordText,
  useSystemAction, useSystemRead, type ToastHandler,
} from './system-controls';
import { editFields, editPayload, formatLogOperationType, initialValues, resources } from './system-resources';

type EditorProps = {
  account: Account;
  resource: SystemResource;
  id?: string;
  onSaved: (message?: string) => void;
  onToast?: ToastHandler;
};

/** 系统资源详情面板，按当前权限切换资料编辑、角色分配、授权配置和手机会话子视图。 */
export function SystemDetail({ account, resource, id, onSaved, onToast }: EditorProps & { id: string }) {
  const generation = account.generation;
  const load = useCallback(() => readSystemDetail(generation, resource, id), [generation, resource, id]);
  const result = useSystemRead(load);
  const [section, setSection] = useState('detail');
  if (!result.data) return <LoadState {...result} />;

  const spec = resources[resource];
  const { data, revision } = result.data;
  const canAssign = resource === 'users' && hasPermission(account, 'sys:user:assignRole') &&
    hasPermission(account, 'sys:role:query');
  const canGrant = resource === 'roles' && ['sys:role:grant', 'sys:menu:query', 'sys:permission:query']
    .every((permission) => hasPermission(account, permission));
  const canManageDevices = resource === 'users' && hasPermission(account, 'sys:user:update');
  const canEdit = resource !== 'operation-logs' && hasPermission(account, spec.permission + ':update');

  const editing = section === 'edit' && canEdit;
  const assigning = section === 'roles' && canAssign;
  const granting = section === 'grants' && canGrant;
  const managingDevices = section === 'devices' && canManageDevices;

  if (editing || assigning || granting || managingDevices) {
    return (
      <>
        <ActionButton label="返回详情" variant="ghost" onPress={() => setSection('detail')} />
        {editing && (
          <SystemEditor
            key={revision ?? 'none'}
            {...{ account, resource, id, onSaved, onToast }}
            original={data}
            revision={revision}
            reload={result.reload}
          />
        )}
        {assigning && <UserRoles {...{ generation, id, onSaved, onToast }} />}
        {granting && <RoleGrants {...{ generation, id, onSaved, onToast }} />}
        {managingDevices && <UserDevices {...{ generation, id, onToast }} />}
      </>
    );
  }

  return (
    <>
      <Actions>
        {canEdit && <ActionButton label="编辑资料" variant="secondary" onPress={() => setSection('edit')} />}
        {canAssign && <ActionButton label="分配角色" variant="secondary" onPress={() => setSection('roles')} />}
        {canManageDevices && <ActionButton label="手机会话" variant="secondary" onPress={() => setSection('devices')} />}
        {canGrant && <ActionButton label="配置授权" variant="secondary" onPress={() => setSection('grants')} />}
      </Actions>
      <SystemRecordDetails resource={resource} record={data} />
    </>
  );
}

/** 系统资源新建与编辑表单，处理菜单类型字段联动、修改邮箱验证码以及保存后权限刷新。 */
export function SystemEditor({
  account, resource, id, onSaved, onToast, original = {}, revision, reload, parentId, parentMenuType,
}: EditorProps & {
  original?: SystemRecord;
  revision?: string;
  reload?: () => void;
  parentId?: string | null;
  parentMenuType?: string;
}) {
  const { revalidateAccount } = useSession();
  const { generation } = account;
  const creating = id === undefined;
  const spec = resources[resource];
  const [values, setValues] = useState(() => {
    if (creating) {
      const defaultMenuType = parentMenuType === 'M' ? 'B' : initialValues.menuType;
      return {
        ...initialValues,
        menuType: defaultMenuType,
        component: defaultMenuType === 'D' ? 'Layout' : '',
        parentId: parentId ?? '',
      } as Record<string, string>;
    }
    return {
      ...fieldsFromRecord(spec.fields, original),
      status: recordText(original.status) || '1',
    };
  });
  const [currentRevision, setCurrentRevision] = useState(revision);
  const [savedStatus, setSavedStatus] = useState(() => recordText(original.status) || '1');
  const action = useSystemAction(onToast);
  const fields = editFields(resource, creating, values.menuType);
  /** 更新单个表单字段；切换菜单类型时同步调整默认组件名与父节点。 */
  const onChange = (key: string, value: string) => setValues((current) => {
    if (key === 'menuType' && value === 'D') return { ...current, menuType: value, component: 'Layout' };
    if (key === 'menuType' && value === 'M' && current.component === 'Layout') {
      return { ...current, menuType: value, component: '' };
    }
    if (key === 'menuType' && value === 'B') {
      return { ...current, menuType: value, component: '' };
    }
    return { ...current, [key]: value };
  });
  const path = `/${resource}${id === undefined ? '' : '/' + id}`;
  const email = (values.email ?? '').trim();

  /** 组装请求体并提交新建或修改；编辑时状态变化同步调用状态接口，随后按需刷新会话账户。 */
  function save() {
    void action.run(async () => {
      // 1. 按资源规范组装提交载荷并发送 POST/PUT 请求，同步保存服务端返回的新版本号。
      const body = editPayload(resource, creating, values, original);
      const saved = await systemRequest(generation, creating ? 'POST' : 'PUT', path, body, currentRevision, creating ? 201 : 200);
      if (saved.revision) {
        setCurrentRevision(saved.revision);
      }

      // 2. 编辑模式下若启用/禁用状态发生变化，按最新版本号同步提交状态变更。
      if (!creating && id && values.status && values.status !== savedStatus) {
        await submitSystemBatch(generation, resource, [id], values.status === '1' ? 'enable' : 'disable');
        setSavedStatus(values.status);
      }

      // 3. 若修改了权限模型或当前登录用户资料，刷新会话状态。
      const currentUserChanged = resource === 'users' && id === account.user.userId;
      if (resource === 'menus' || resource === 'roles' || resource === 'permissions' || currentUserChanged) {
        await revalidateAccount();
      }
      onSaved(creating ? '创建成功' : '保存成功');
    });
  }

  return (
    <Panel>
      <Fields fields={fields} values={values} onChange={onChange} disabled={action.busy} />
      {resource === 'users' && !creating && email && email.toLowerCase() !== recordText(original.email).toLowerCase() && (
        <EmailVerification {...{ generation, values, onChange, email, onToast }} path={path + '/email-change-code'} disabled={action.busy} />
      )}
      <Actions>
        <ActionButton label="保存" onPress={save} loading={action.busy} />
        {action.feedback?.failed && reload && (
          <ActionButton label="重新读取详情" variant="secondary" onPress={reload} disabled={action.busy} />
        )}
      </Actions>
    </Panel>
  );
}

/** 按字段配置将系统记录渲染为苹果设置风格的双列键值行。 */
function Details({ record, fields }: {
  record: SystemRecord;
  fields: readonly {
    key: string;
    label: string;
    options?: readonly { label: string; value: string }[];
    format?: (value: unknown, record: SystemRecord) => string;
  }[];
}) {
  return fields.map(({ key, label, options, format }) => {
    const value = recordText(record[key]);
    const display = format
      ? format(record[key], record)
      : options?.find((option) => option.value === value)?.label ?? value;
    return <DetailRow key={key} label={label} value={display || '—'} />;
  });
}

/** 渲染系统记录详情卡片，操作日志与普通资源（含用户扩展字段）分开展示。 */
function SystemRecordDetails({ resource, record }: { resource: SystemResource; record: SystemRecord }) {
  const spec = resources[resource];
  if (resource === 'operation-logs') {
    return (
      <DetailCard>
        <Details record={record} fields={[
          { key: 'logId', label: '日志 ID' }, { key: 'userId', label: '操作人 ID' },
          { key: 'operationType', label: '操作类型', format: (value, row) => formatLogOperationType(recordText(value), row) },
          { key: 'operationTarget', label: '操作模块' },
          { key: 'targetId', label: '目标 ID' }, { key: 'permissionCode', label: '权限' },
          { key: 'result', label: '结果', options: [{ value: '1', label: '成功' }, { value: '0', label: '失败' }] },
          { key: 'errorMessage', label: '错误详情' }, { key: 'ipAddress', label: 'IP 地址' },
          { key: 'operationTime', label: '操作时间', format: formatLocalTime },
        ]} />
        {record.operationData != null && (
          <DetailRow label="操作数据" value={JSON.stringify(record.operationData, null, 2)} mono />
        )}
      </DetailCard>
    );
  }

  const fields = [
    { key: spec.id, label: 'ID' },
    resource === 'users' ? { key: 'username', label: '用户名' } : { key: spec.caption, label: '编码' },
    ...spec.fields,
    { key: 'createTime', label: '创建时间', format: formatLocalTime },
    { key: 'updateTime', label: '修改时间', format: formatLocalTime },
  ];
  return (
    <DetailCard>
      <DetailRow label={resource === 'users' ? '昵称' : '名称'} value={recordText(record[spec.name])} />
      <DetailRow label="状态">
        <AdminBadge label={record.status === 1 ? '已启用' : '已禁用'} tone={record.status === 1 ? 'success' : 'neutral'} dot />
      </DetailRow>
      <Details record={record} fields={fields} />
      {resource === 'users' && (
        <Details record={record} fields={[
          { key: 'hasPassword', label: '密码状态', format: (value) => (value ? '已设置' : '未设置') },
          {
            key: 'roles',
            label: '关联角色',
            format: (value) =>
              Array.isArray(value) && value.length
                ? value.map((role) => recordText((role as SystemRecord).roleName)).join('、')
                : '—',
          },
          { key: 'lastLoginTime', label: '最近登录', format: formatLocalTime },
          { key: 'lastLoginIp', label: '登录 IP' },
          { key: 'lastLoginLocation', label: '登录地点' },
        ]} />
      )}
    </DetailCard>
  );
}
