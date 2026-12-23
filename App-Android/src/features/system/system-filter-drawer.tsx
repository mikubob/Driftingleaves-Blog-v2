import { useCallback, useState } from 'react';

import { readSystemDictionary, type OperationLogType, type SystemResource } from '@/api/system';
import { DateTimeRangeFields } from '@/components/date-time-range-fields';
import { FilterDrawer, SearchableFilterOptions } from '@/components/filter-drawer';
import { ActionButton } from '@/components/pressable-scale';
import { ThemedText } from '@/components/themed-text';
import { dateTimeRangeError } from '@/lib/date-time-range';
import { Fields, recordText, useSystemRead, type Values } from './system-controls';
import { logTargetOptions, resources } from './system-resources';

/** 查询可筛选的角色，读取失败时可沿用角色 ID 筛选。 */
function RoleFilter({
  generation, value, onChange,
}: { generation: string; value: string; onChange: (value: string) => void }) {
  const load = useCallback(() => readSystemDictionary(generation, 'roles'), [generation]);
  const { data, failed, reload } = useSystemRead(load);
  if (data) {
    return (
      <SearchableFilterOptions label="角色" value={value} onChange={onChange}
        options={data.map((role) => ({ label: recordText(role.roleName), value: recordText(role.roleId) }))} />
    );
  }
  if (!failed) return <ThemedText type="small" themeColor="textSecondary">正在加载角色…</ThemedText>;
  return (
    <>
      <ThemedText type="small" themeColor="danger">角色加载失败</ThemedText>
      <ActionButton label="重新加载角色" variant="secondary" onPress={reload} />
      <Fields fields={[{ key: 'roleId', label: '角色 ID' }]} values={{ roleId: value }}
        onChange={(_, next) => onChange(next)} />
    </>
  );
}

/**
 * 系统列表筛选
 * 应用操作日志筛选条件前，先校验起止时间。
 */
export function SystemFilterDrawer({
  resource, generation, canReadRoles, operationTypes, filters, close, apply,
}: {
  resource: SystemResource;
  generation: string;
  canReadRoles: boolean;
  operationTypes: { data?: readonly OperationLogType[]; failed?: string; reload: () => void };
  filters: Values;
  close: () => void;
  apply: (filters: Values) => void;
}) {
  const [draft, setDraft] = useState(filters);
  const [error, setError] = useState('');
  const [exactTime, setExactTime] = useState(false);
  const log = resource === 'operation-logs';
  const begin = draft.begin?.trim() ?? '';
  const end = draft.end?.trim() ?? '';

  function update(key: string, value: string) {
    setDraft((current) => ({ ...current, [key]: value }));
    setError('');
  }

  function submit() {
    const idKeys = log ? ['userId', 'targetId'] : resource === 'users' ? ['roleId'] : [];
    if (idKeys.some((key) => draft[key]?.trim() && !/^[1-9]\d{0,18}$/.test(draft[key].trim()))) {
      setError('ID 必须为 1–19 位数字，且不能以 0 开头');
      return;
    }
    const rangeError = log ? dateTimeRangeError({ begin, end }) : '';
    if (rangeError) {
      setError(rangeError);
      return;
    }
    apply(draft);
  }

  return (
    <FilterDrawer close={close} error={error} onReset={() => apply({})} onApply={submit}>
      {log && (
        <>
          <SearchableFilterOptions label="操作类型" value={draft.operationType ?? ''}
            options={operationTypes.data?.map(({ code, label }) => ({ value: code, label })) ?? []}
            onChange={(value) => update('operationType', value)} customCode={/^[A-Za-z0-9:_-]{1,32}$/} />
          {!operationTypes.data && !operationTypes.failed && (
            <ThemedText type="small" themeColor="textSecondary">正在加载操作类型…</ThemedText>
          )}
          {operationTypes.failed && (
            <>
              <ThemedText type="small" themeColor="danger">操作类型加载失败</ThemedText>
              <ActionButton label="重新加载操作类型" variant="secondary" onPress={operationTypes.reload} />
            </>
          )}
          <SearchableFilterOptions label="操作模块" options={logTargetOptions} value={draft.operationTarget ?? ''}
            onChange={(value) => update('operationTarget', value)} customCode={/^[A-Za-z0-9:_-]{1,100}$/} />
        </>
      )}
      <Fields fields={resources[resource].filters} values={draft} onChange={update} />
      {log && <DateTimeRangeFields begin={draft.begin ?? ''} end={draft.end ?? ''} onChange={update}
        exact={exactTime} onToggleExact={() => setExactTime((current) => !current)} />}
      {resource === 'users' && (canReadRoles ? (
        <RoleFilter generation={generation} value={draft.roleId ?? ''} onChange={(value) => update('roleId', value)} />
      ) : (
        <Fields fields={[{ key: 'roleId', label: '角色 ID' }]} values={draft} onChange={update} />
      ))}
    </FilterDrawer>
  );
}
