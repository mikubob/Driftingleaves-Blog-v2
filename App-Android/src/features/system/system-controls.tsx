
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { StyleSheet, TextInput, useColorScheme, View } from 'react-native';

import { systemRequest, type SystemRecord } from '@/api/system';
import { FilterOptionGroup } from '@/components/filter-drawer';
import { ActionButton } from '@/components/pressable-scale';
import { ResourceErrorCard, ResourceListSkeleton } from '@/components/resource-state-view';
import { ThemedText } from '@/components/themed-text';
import type { ToastTone } from '@/components/toast-pill';
import { cardShadow, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { isSessionEnded, SessionError, sessionErrorText } from '@/lib/api-client';
import { useSession } from '@/session/session';

export type Values = Record<string, string>;
export type Field = {
  key: string;
  label: string;
  options?: readonly { label: string; value: string }[];
  secure?: boolean;
  multiline?: boolean;
};

export const statusOptions = [
  { label: '启用', value: '1' },
  { label: '禁用', value: '0' },
];

/** 将记录中的字符串或数字字段安全转为文本，其他类型返回空串。 */
export function recordText(value: unknown) {
  return typeof value === 'string' || typeof value === 'number' ? String(value) : '';
}

/** 按字段定义从系统记录中提取表单初始值映射。 */
export function fieldsFromRecord(fields: readonly Field[], record: SystemRecord): Values {
  return Object.fromEntries(fields.map(({ key }) => [key, recordText(record[key])]));
}

/** 从未知字段中提取字符串 ID 数组。 */
export function listIds(value: unknown): string[] {
  if (!Array.isArray(value)) return [];
  return value.filter((id): id is string => typeof id === 'string');
}

/** 在已选 ID 列表中切换指定 ID 的选中状态。 */
export function toggleId(ids: readonly string[], id: string) {
  return ids.includes(id) ? ids.filter((selected) => selected !== id) : [...ids, id];
}

/** 系统管理通用卡片容器。 */
export function Panel({ children }: { children: ReactNode }) {
  const colors = useTheme();
  const isDark = useColorScheme() === 'dark';
  return (
    <View style={[styles.panel, { backgroundColor: colors.surface, borderColor: colors.hairline }, cardShadow(isDark)]}>
      {children}
    </View>
  );
}

/** 系统管理通用横向换行操作按钮组容器。 */
export function Actions({ children }: { children: ReactNode }) {
  return <View style={styles.actions}>{children}</View>;
}

/** 根据字段定义渲染文本输入框或单选选项组。 */
export function Fields({
  fields, values, onChange, disabled = false,
}: {
  fields: readonly Field[];
  values: Values;
  onChange: (key: string, value: string) => void;
  disabled?: boolean;
}) {
  const colors = useTheme();
  const [focusedKey, setFocusedKey] = useState<string | null>(null);
  return fields.map(({ key, label, options, secure, multiline }) => (
    <View key={key} style={styles.field}>
      {options && !disabled ? (
        <FilterOptionGroup label={label} options={options} value={values[key] ?? ''} onChange={(value) => onChange(key, value)} />
      ) : options ? (
        <ThemedText type="small">{label}  {options.find((option) => option.value === values[key])?.label ?? '—'}</ThemedText>
      ) : (
        <>
          <ThemedText type="smallBold" themeColor="textSecondary">{label}</ThemedText>
          <TextInput
            accessibilityLabel={label}
            style={[
              styles.input,
              multiline && styles.multilineInput,
              {
                color: colors.text,
                borderColor: focusedKey === key ? colors.selectionBorder : colors.border,
                backgroundColor: colors.background,
              },
            ]}
            value={values[key] ?? ''}
            editable={!disabled}
            onFocus={() => setFocusedKey(key)}
            onBlur={() => setFocusedKey((current) => (current === key ? null : current))}
            onChangeText={(value) => onChange(key, value)}
            secureTextEntry={secure}
            multiline={multiline}
            autoCapitalize="none"
            autoCorrect={false}
          />
        </>
      )}
    </View>
  ));
}

/** 将 ISO 时间字符串格式化为本机时区 24 小时制文本。 */
export function formatLocalTime(value: unknown) {
  const raw = recordText(value);
  if (!raw) return '';
  const parsed = new Date(raw);
  if (Number.isNaN(parsed.getTime())) return raw;
  return parsed.toLocaleString('zh-CN', { hour12: false });
}

/** 校验密码长度（8～64 字符且 UTF-8 不超过 72 字节），不做 trim。 */
export function validatePasswordInput(password: string): string | null {
  const chars = Array.from(password).length;
  if (chars < 8 || chars > 64) {
    return '密码长度须为 8～64 个字符';
  }
  let bytes = 0;
  for (const ch of password) {
    const codePoint = ch.codePointAt(0) ?? 0;
    bytes += codePoint <= 0x7f ? 1 : codePoint <= 0x7ff ? 2 : codePoint <= 0xffff ? 3 : 4;
  }
  if (bytes > 72) {
    return '密码 UTF-8 字节数不能超过 72 字节';
  }
  return null;
}

/** 提取系统管理接口的可读错误文案，优先展示服务端明确的业务提示。 */
export function errorText(error: unknown) {
  if (error instanceof SessionError && error.serverMessage &&
      ['FORBIDDEN', 'STATE_CONFLICT', 'RESOURCE_IN_USE', 'VALIDATION_ERROR', 'NOT_FOUND', 'UNIQUE_CONFLICT', 'LAST_ADMIN', 'BAD_REQUEST'].includes(error.code)) {
    return error.serverMessage;
  }
  return sessionErrorText(error, '操作失败，请重试');
}

/** 读取当前页或详情，切换筛选及退出页面时丢弃原请求结果。 */
export function useSystemRead<T>(load: () => Promise<T>) {
  const { restore } = useSession();
  const [result, setResult] = useState<{ data?: T; failed?: string }>({});
  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    let active = true;
    const timer = setTimeout(() => {
      setResult({});
      void load().then((data) => {
        if (active) setResult({ data });
      }).catch((error) => {
        if (!active) return;
        setResult({ failed: errorText(error) });
        if (isSessionEnded(error)) void restore();
      });
    }, 0);
    return () => {
      clearTimeout(timer);
      active = false;
    };
  }, [load, attempt, restore]);
  return { ...result, reload: () => setAttempt((current) => current + 1) };
}

/** 根据加载结果渲染错误重试卡片或骨架屏占位。 */
export function LoadState({ failed, reload }: { failed?: string; reload: () => void }) {
  if (failed) return <ResourceErrorCard message={failed} onRetry={reload} />;
  return <ResourceListSkeleton count={2} />;
}

export type ToastHandler = (text: string, tone?: ToastTone) => void;

/** 逐个提交写操作，并通过 Toast 回调反馈成功或失败消息。 */
export function useSystemAction(onToast?: ToastHandler) {
  const { restore, revalidateAccount } = useSession();
  const running = useRef(false);
  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState<{ text: string; failed?: boolean }>();
  /** 串行执行写操作，并按错误类型触发会话恢复或权限重验。 */
  async function run(action: () => Promise<void>, success?: string) {
    // 1. 防止并发重复提交并清空上次提示。
    if (running.current) return;
    running.current = true;
    setBusy(true);
    setFeedback(undefined);

    // 2. 执行业务操作并按结果触发轻提示或同步会话状态。
    try {
      await action();
      if (success) {
        setFeedback({ text: success });
        onToast?.(success, 'success');
      }
    } catch (error) {
      const message = errorText(error);
      setFeedback({ text: message, failed: true });
      onToast?.(message, 'error');
      if (isSessionEnded(error)) await restore();
      if (error instanceof SessionError && error.code === 'FORBIDDEN') await revalidateAccount();
    } finally {
      // 3. 释放运行锁并恢复按钮状态。
      running.current = false;
      setBusy(false);
    }
  }
  return { busy, feedback, run };
}

/** 展示操作成功或失败的行内状态提示文本。 */
export function Feedback({ notice }: { notice?: { text: string; failed?: boolean } }) {
  if (!notice) return null;
  return (
    <ThemedText accessibilityLiveRegion="polite" type="small" themeColor={notice.failed ? 'danger' : 'textSecondary'}>
      {notice.text}
    </ThemedText>
  );
}

/** 邮箱验证码输入与发送控件，用于修改用户邮箱时的二次验证。 */
export function EmailVerification({
  generation, path, email, values, onChange, disabled, onToast,
}: {
  generation: string;
  path: string;
  email: string;
  values: Values;
  onChange: (key: string, value: string) => void;
  disabled: boolean;
  onToast?: ToastHandler;
}) {
  const action = useSystemAction(onToast);
  const [cooldownUntil, setCooldownUntil] = useState(0);
  const [now, setNow] = useState(() => Date.now());
  const prevEmail = useRef(email);

  useEffect(() => {
    if (prevEmail.current !== email) {
      prevEmail.current = email;
      if (values.emailCode) onChange('emailCode', '');
    }
  }, [email, onChange, values.emailCode]);

  const remaining = Math.max(0, Math.ceil((cooldownUntil - now) / 1000));
  useEffect(() => {
    if (remaining <= 0) return;
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [remaining]);

  const validEmail = email.length <= 254 && /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email);

  return (
    <>
      <Fields fields={[{ key: 'emailCode', label: '邮箱验证码' }]} values={values} onChange={onChange} disabled={disabled} />
      <ActionButton
        label={remaining > 0 ? `${remaining} 秒后重发` : '发送邮箱验证码'}
        variant="secondary"
        disabled={disabled || action.busy || !validEmail || remaining > 0}
        onPress={() => void action.run(async () => {
          try {
            await systemRequest(generation, 'POST', path, { email });
            const sentAt = Date.now();
            setCooldownUntil(sentAt + 60_000);
            setNow(sentAt);
          } catch (failure) {
            if (failure instanceof SessionError && failure.retryAfter) {
              const limitedAt = Date.now();
              setCooldownUntil(limitedAt + failure.retryAfter * 1000);
              setNow(limitedAt);
            }
            throw failure;
          }
        }, '验证码已发送')}
      />
    </>
  );
}

const styles = StyleSheet.create({
  panel: { borderWidth: 1, borderRadius: Radii.card, padding: 14, gap: 10 },
  actions: { flexDirection: 'row', flexWrap: 'wrap', gap: 8, alignItems: 'center' },
  field: { gap: 6 },
  input: { borderWidth: 1, borderRadius: Radii.control, paddingHorizontal: 13, paddingVertical: 11, minHeight: 48, fontSize: 14.5 },
  multilineInput: { minHeight: 88, textAlignVertical: 'top' },
});
