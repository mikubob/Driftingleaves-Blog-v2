import { DateTimePicker } from '@expo/ui/community/datetime-picker';
import { router, useFocusEffect } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Platform, StyleSheet, TextInput, useWindowDimensions, View } from 'react-native';

import {
  readConfigDetail,
  readConfigs,
  updateConfig,
  type ConfigItem,
  type ConfigKey,
  type DiscussionConfigValue,
  type SiteConfigValue,
} from '@/api/config';
import { AdminBadge } from '@/components/admin-badge';
import { AdminScreen } from '@/components/admin-screen';
import { BottomSheet } from '@/components/bottom-sheet';
import { ElasticSwitch } from '@/components/elastic-switch';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ResourceEmptyCard, ResourceErrorCard, ResourceListSkeleton } from '@/components/resource-state-view';
import { ThemedText } from '@/components/themed-text';
import { ToastPill, type ToastTone } from '@/components/toast-pill';
import { DASHBOARD_HREF } from '@/constants/routes';
import { cardShadow, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { isSessionEnded, SessionError, sessionErrorText } from '@/lib/api-client';
import { dateForPicker, dateFromPicker, validDateOnly } from '@/lib/date-only.mjs';
import { canBrowseConfigs, hasPermission, useSession } from '@/session/session';

const CONFIG_META: Record<ConfigKey, { label: string; subtitle: string }> = {
  site: { label: '站点信息', subtitle: '标题、描述、备案号、建站日期与公开开关' },
  comment: { label: '评论设置', subtitle: '评论总开关与新评论审核策略（仅后台）' },
  message: { label: '留言设置', subtitle: '留言总开关与新留言审核策略（仅后台）' },
};

/** 将服务端 ISO 时间格式化为中文 24 小时制本地时间，解析失败时原样回显。 */
function formatLocalTime(iso?: string) {
  if (!iso) return '—';
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return iso;
  return date.toLocaleString('zh-CN', { hour12: false });
}

/** 安全提取字符串配置字段，非字符串值回退为空串。 */
function asString(value: unknown): string {
  return typeof value === 'string' ? value : '';
}

/** 安全提取布尔配置字段，非布尔值回退为指定默认值。 */
function asBoolean(value: unknown, fallback = true): boolean {
  return typeof value === 'boolean' ? value : fallback;
}

/** 站点配置管理页面，按配置键维护站点信息、评论设置与留言设置，并处理并发版本冲突。 */
export default function ConfigsScreen() {
  const colors = useTheme();
  const { fontScale } = useWindowDimensions();
  const symbolBox = Platform.OS === 'ios' ? 20 : Math.ceil(20 * Math.max(1, fontScale));
  const isDark = colors.isDark;
  const { state, restore } = useSession();
  const account = state.phase === 'ready' && canBrowseConfigs(state.account) ? state.account : undefined;
  const generation = account?.generation;
  const canUpdate = !!account && hasPermission(account, 'blog:config:update');

  const [rows, setRows] = useState<ConfigItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState('');

  const [activeKey, setActiveKey] = useState<ConfigKey | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detailError, setDetailError] = useState('');
  const [revision, setRevision] = useState<string | null>(null);
  const [serverSnapshot, setServerSnapshot] = useState<ConfigItem | null>(null);

  // 站点信息字段
  const [titleInput, setTitleInput] = useState('');
  const [descInput, setDescInput] = useState('');
  const [icpInput, setIcpInput] = useState('');
  const [policeInput, setPoliceInput] = useState('');
  const [startDateInput, setStartDateInput] = useState('');
  const [datePickerOpen, setDatePickerOpen] = useState(false);
  const [isPublicInput, setIsPublicInput] = useState<0 | 1>(1);

  // 评论/留言配置字段
  const [enabledInput, setEnabledInput] = useState(true);
  const [reviewRequiredInput, setReviewRequiredInput] = useState(true);

  // 通用后台说明
  const [remarkInput, setRemarkInput] = useState('');

  const [formError, setFormError] = useState('');
  const [formConflict, setFormConflict] = useState(false);
  const [saving, setSaving] = useState(false);
  const [notice, setNotice] = useState<{ text: string; tone: ToastTone }>();

  const listRequest = useRef(0);
  const detailRequest = useRef(0);

  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(() => setNotice(undefined), 3800);
    return () => clearTimeout(timer);
  }, [notice]);

  /** 加载可管理的站点配置列表。 */
  const loadList = useCallback(
    async (pullRefresh = false) => {
      if (!generation) return;
      const attempt = ++listRequest.current;
      setLoading(true);
      if (pullRefresh) setRefreshing(true);
      setError('');
      try {
        const result = await readConfigs(generation);
        if (attempt !== listRequest.current) return;
        setRows(result);
      } catch (failure) {
        if (attempt !== listRequest.current) return;
        if (isSessionEnded(failure)) void restore();
        else setError(sessionErrorText(failure, '站点配置加载失败'));
      } finally {
        if (attempt === listRequest.current) {
          setLoading(false);
          setRefreshing(false);
        }
      }
    },
    [generation, restore],
  );

  useFocusEffect(
    useCallback(() => {
      void loadList();
      return () => {
        listRequest.current += 1;
        detailRequest.current += 1;
      };
    }, [loadList]),
  );

  /** 将服务端返回的配置对象回填到对应表单字段。 */
  function fillFormFromConfig(config: ConfigItem) {
    const val = config.configValue;
    if (config.configKey === 'site') {
      setTitleInput(asString(val.title));
      setDescInput(asString(val.description));
      setIcpInput(asString(val.icp));
      setPoliceInput(asString(val.publicSecurityRecord));
      setStartDateInput(asString(val.startDate));
      setIsPublicInput(config.isPublic);
    } else {
      setEnabledInput(asBoolean(val.enabled, true));
      setReviewRequiredInput(asBoolean(val.reviewRequired, true));
      setIsPublicInput(0);
    }
    setRemarkInput(config.description ?? '');
  }

  /** 按配置键打开详情抽屉并拉取最新配置与版本号，支持冲突时仅刷新版本并保留输入。 */
  async function openDetail(configKey: ConfigKey, keepInputs = false) {
    if (!generation) return;
    // 1. 递增详情请求序号，非保留输入模式下重置旧版本快照与冲突状态。
    const attempt = ++detailRequest.current;
    setActiveKey(configKey);
    setDetailLoading(true);
    setDetailError('');
    setFormError('');
    if (!keepInputs) {
      setRevision(null);
      setServerSnapshot(null);
      setFormConflict(false);
    }
    try {
      // 2. 读取最新配置详情；保留输入时仅更新版本号并提示，否则用服务端内容覆盖表单。
      const result = await readConfigDetail(generation, configKey);
      if (attempt !== detailRequest.current) return;
      setRevision(result.revision);
      setServerSnapshot(result.config);
      if (!keepInputs) {
        fillFormFromConfig(result.config);
      } else {
        setFormConflict(false);
        setNotice({ text: '已同步最新版本，已保留你的当前输入', tone: 'neutral' });
      }
    } catch (failure) {
      if (attempt !== detailRequest.current) return;
      if (isSessionEnded(failure)) {
        setActiveKey(null);
        void restore();
      } else {
        setDetailError(sessionErrorText(failure, '配置详情加载失败'));
      }
    } finally {
      if (attempt === detailRequest.current) {
        setDetailLoading(false);
      }
    }
  }

  /** 校验并保存当前打开的配置项，评论与留言策略固定保持仅后台可见。 */
  async function submitSave() {
    if (!generation || !activeKey || !revision || saving) return;
    setFormError('');

    // 1. 按配置键校验并组装请求载荷与公开标记。
    let configValue: SiteConfigValue | DiscussionConfigValue;
    let isPublic: 0 | 1;

    if (activeKey === 'site') {
      const title = titleInput.trim();
      const startDate = startDateInput.trim();
      if (!title || title.length > 100) {
        setFormError('站点标题不能为空，且不超过 100 字');
        return;
      }
      if (startDate && !validDateOnly(startDate)) {
        setFormError('请选择有效的建站日期');
        return;
      }
      configValue = {
        title,
        description: descInput.trim(),
        icp: icpInput.trim(),
        publicSecurityRecord: policeInput.trim(),
        startDate: startDate || null,
      };
      isPublic = isPublicInput;
    } else {
      configValue = {
        enabled: enabledInput,
        reviewRequired: reviewRequiredInput,
      };
      // 评论与留言策略仅后台使用，固定不公开。
      isPublic = 0;
    }

    // 2. 携带并发版本号提交更新，并同步最新快照与外层配置列表。
    setSaving(true);
    try {
      const saved = await updateConfig(generation, activeKey, revision, {
        configValue,
        description: remarkInput.trim() || null,
        isPublic,
      });
      setRevision(saved.revision);
      setServerSnapshot(saved.config);
      fillFormFromConfig(saved.config);
      setFormConflict(false);
      setNotice({ text: `「${CONFIG_META[activeKey].label}」已保存`, tone: 'success' });
      void loadList();
    } catch (failure) {
      // 3. 区分会话失效、412 版本冲突与普通保存错误。
      if (isSessionEnded(failure)) {
        setActiveKey(null);
        void restore();
      } else if (failure instanceof SessionError && (failure.status === 412 || failure.code === 'REVISION_CONFLICT')) {
        setFormConflict(true);
        setFormError('该配置已被其他端修改。可点击“读取最新并保留输入”后重新提交。');
      } else {
        setFormError(sessionErrorText(failure, '保存配置失败'));
      }
    } finally {
      setSaving(false);
    }
  }

  /** 生成配置卡片的简明摘要文案。 */
  function renderSummaryPreview(item: ConfigItem) {
    if (item.configKey === 'site') {
      const title = asString(item.configValue.title) || '未设置标题';
      const start = asString(item.configValue.startDate);
      return start ? `${title} · 建站 ${start}` : title;
    }
    const enabled = asBoolean(item.configValue.enabled, true);
    const review = asBoolean(item.configValue.reviewRequired, true);
    return `${enabled ? '已开启' : '已关闭'} · ${review ? '新内容需审核' : '免审核'}`;
  }

  if (!account) return null;

  return (
    <>
      <AdminScreen
        title="站点配置"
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
        refreshing={refreshing}
        onRefresh={() => void loadList(true)}>
        {loading && rows.length === 0 ? <ResourceListSkeleton count={3} /> : null}

        {!loading && error ? (
          <ResourceErrorCard message={error} onRetry={() => void loadList()} />
        ) : null}

        {!loading && !error && rows.length === 0 ? (
          <ResourceEmptyCard icon={{ ios: 'gearshape', android: 'settings' }} title="暂无可管理的站点配置" />
        ) : null}

        {rows.length > 0 ? (
          <View style={styles.list}>
            {rows.map((item) => {
              const meta = CONFIG_META[item.configKey];
              return (
                <PressableScale
                  key={item.configKey}
                  accessibilityRole="button"
                  accessibilityLabel={`编辑${meta.label}`}
                  onPress={() => void openDetail(item.configKey)}
                  style={[
                    styles.card,
                    { backgroundColor: colors.surface, borderColor: colors.hairline },
                    cardShadow(isDark),
                  ]}>
                  <View style={styles.cardTop}>
                    <View style={styles.cardTitleWrap}>
                      <ThemedText type="smallBold">{meta.label}</ThemedText>
                      <ThemedText type="small" themeColor="textMuted">
                        键名：{item.configKey}
                      </ThemedText>
                    </View>
                    <AdminBadge
                      label={item.isPublic === 1 ? '公开' : '仅后台'}
                      tone={item.isPublic === 1 ? 'success' : 'neutral'}
                      pill
                    />
                  </View>
                  <ThemedText type="small" themeColor="textSecondary">
                    {renderSummaryPreview(item)}
                  </ThemedText>
                  <View style={styles.cardFooter}>
                    <ThemedText type="small" themeColor="textMuted">
                      更新：{formatLocalTime(item.updateTime)}
                    </ThemedText>
                    <SymbolView
                      name={{ ios: 'chevron.right', android: 'chevron_right' }}
                      size={16}
                      tintColor={colors.textMuted}
                      accessible={false}
                    />
                  </View>
                </PressableScale>
              );
            })}
          </View>
        ) : null}
      </AdminScreen>
      <ToastPill message={notice?.text} tone={notice?.tone} />

      {activeKey ? (
        <BottomSheet
          title={`${CONFIG_META[activeKey].label}（${activeKey}）`}
          toast={{ message: notice?.text, tone: notice?.tone }}
          footer={!detailLoading && !detailError && canUpdate ? (
            <ActionButton
              label="保存配置"
              loading={saving}
              onPress={() => void submitSave()}
              disabled={!revision}
            />
          ) : undefined}
          dismissDisabled={saving}
          close={() => {
            detailRequest.current += 1;
            setDatePickerOpen(false);
            setActiveKey(null);
          }}>
          {detailLoading ? (
            <View style={styles.centerBox}>
              <ActivityIndicator color={colors.text} />
              <ThemedText type="small" themeColor="textSecondary">
                正在读取最新配置…
              </ThemedText>
            </View>
          ) : detailError ? (
            <ResourceErrorCard message={detailError} onRetry={() => void openDetail(activeKey)} />
          ) : (
            <View style={styles.form}>
              <View style={styles.metaStrip}>
                <AdminBadge
                  label={activeKey === 'site' ? (isPublicInput === 1 ? '公开配置' : '隐藏配置') : '仅后台配置'}
                  tone={activeKey === 'site' && isPublicInput === 1 ? 'success' : 'neutral'}
                  pill
                />
                {serverSnapshot?.updateTime ? (
                  <ThemedText type="small" themeColor="textMuted">
                    最近更新：{formatLocalTime(serverSnapshot.updateTime)}
                  </ThemedText>
                ) : null}
              </View>

              {activeKey === 'site' ? (
                <>
                  <View style={styles.field}>
                    <ThemedText type="small" themeColor="textSecondary">
                      站点标题 *
                    </ThemedText>
                    <TextInput
                      value={titleInput}
                      onChangeText={setTitleInput}
                      editable={canUpdate && !saving}
                      maxLength={100}
                      placeholder="请输入站点标题"
                      placeholderTextColor={colors.textMuted}
                      style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
                    />
                  </View>
                  <View style={styles.field}>
                    <ThemedText type="small" themeColor="textSecondary">
                      站点描述
                    </ThemedText>
                    <TextInput
                      value={descInput}
                      onChangeText={setDescInput}
                      editable={canUpdate && !saving}
                      maxLength={500}
                      multiline
                      placeholder="站点简介"
                      placeholderTextColor={colors.textMuted}
                      style={[
                        styles.input,
                        styles.multiline,
                        { color: colors.text, borderColor: colors.border, backgroundColor: colors.background },
                      ]}
                    />
                  </View>
                  <View style={styles.field}>
                    <ThemedText type="small" themeColor="textSecondary">
                      ICP 备案
                    </ThemedText>
                    <TextInput
                      value={icpInput}
                      onChangeText={setIcpInput}
                      editable={canUpdate && !saving}
                      maxLength={100}
                      placeholder="例如：京ICP备XXXXXXXX号"
                      placeholderTextColor={colors.textMuted}
                      style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
                    />
                  </View>
                  <View style={styles.field}>
                    <ThemedText type="small" themeColor="textSecondary">
                      公安备案
                    </ThemedText>
                    <TextInput
                      value={policeInput}
                      onChangeText={setPoliceInput}
                      editable={canUpdate && !saving}
                      maxLength={100}
                      placeholder="选填"
                      placeholderTextColor={colors.textMuted}
                      style={[styles.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.background }]}
                    />
                  </View>
                  <View style={styles.field}>
                    <ThemedText type="small" themeColor="textSecondary">
                      建站日期
                    </ThemedText>
                    <ActionButton
                      label={startDateInput || '选择日期'}
                      accessibilityLabel={`建站日期，${startDateInput || '未设置'}`}
                      variant="secondary"
                      disabled={!canUpdate || saving}
                      leading={<SymbolView name={{ ios: 'calendar', android: 'calendar_month' }} size={20} style={{ width: symbolBox, height: symbolBox }} tintColor={colors.info} accessible={false} />}
                      onPress={() => setDatePickerOpen(true)}
                    />
                    {startDateInput && canUpdate ? (
                      <ActionButton label="清除日期" variant="ghost" disabled={saving} onPress={() => setStartDateInput('')} />
                    ) : null}
                    {datePickerOpen && (
                      <DateTimePicker
                        mode="date"
                        presentation="dialog"
                        value={validDateOnly(startDateInput) ? dateForPicker(startDateInput) : new Date()}
                        accentColor={colors.info}
                        themeVariant={isDark ? 'dark' : 'light'}
                        positiveButton={{ label: '确定' }}
                        negativeButton={{ label: '取消' }}
                        onDismiss={() => setDatePickerOpen(false)}
                        onValueChange={(_, date) => {
                          setStartDateInput(dateFromPicker(date));
                          setDatePickerOpen(false);
                          setFormError('');
                        }}
                      />
                    )}
                  </View>
                  <View style={[styles.switchRow, { borderColor: colors.hairline }]}>
                    <View style={styles.switchText}>
                      <ThemedText type="smallBold">公开站点信息</ThemedText>
                      <ThemedText type="small" themeColor="textMuted">
                        开启后通过公开接口返回站点基本信息
                      </ThemedText>
                    </View>
                    <ElasticSwitch
                      value={isPublicInput === 1}
                      onValueChange={(next) => setIsPublicInput(next ? 1 : 0)}
                      disabled={!canUpdate || saving}
                      accessibilityLabel="公开站点信息"
                    />
                  </View>
                </>
              ) : (
                <>
                  <View style={[styles.switchRow, { borderColor: colors.hairline }]}>
                    <View style={styles.switchText}>
                      <ThemedText type="smallBold">
                        开启{activeKey === 'comment' ? '评论' : '留言'}
                      </ThemedText>
                      <ThemedText type="small" themeColor="textMuted">
                        关闭后限制新增与编辑，历史查询和管理仍保留
                      </ThemedText>
                    </View>
                    <ElasticSwitch
                      value={enabledInput}
                      onValueChange={setEnabledInput}
                      disabled={!canUpdate || saving}
                      accessibilityLabel={`开启${activeKey === 'comment' ? '评论' : '留言'}`}
                    />
                  </View>
                  <View style={[styles.switchRow, { borderColor: colors.hairline }]}>
                    <View style={styles.switchText}>
                      <ThemedText type="smallBold">新内容需审核</ThemedText>
                      <ThemedText type="small" themeColor="textMuted">
                        此项为后台策略，不会出现在公开站点配置响应中
                      </ThemedText>
                    </View>
                    <ElasticSwitch
                      value={reviewRequiredInput}
                      onValueChange={setReviewRequiredInput}
                      disabled={!canUpdate || saving}
                      accessibilityLabel="新内容需审核"
                    />
                  </View>
                </>
              )}

              <View style={styles.field}>
                <ThemedText type="small" themeColor="textSecondary">
                  后台说明
                </ThemedText>
                <TextInput
                  value={remarkInput}
                  onChangeText={setRemarkInput}
                  editable={canUpdate && !saving}
                  maxLength={255}
                  multiline
                  placeholder="仅后台可见的备注说明"
                  placeholderTextColor={colors.textMuted}
                  style={[
                    styles.input,
                    styles.multilineSmall,
                    { color: colors.text, borderColor: colors.border, backgroundColor: colors.background },
                  ]}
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
                    onPress={() => void openDetail(activeKey, true)}
                    disabled={saving}
                  />
                  <ActionButton
                    label="放弃修改并重置"
                    variant="ghost"
                    onPress={() => void openDetail(activeKey, false)}
                    disabled={saving}
                  />
                </View>
              ) : null}

              {!canUpdate ? (
                <ThemedText type="small" themeColor="textMuted">
                  当前账号仅具查看权限，无法修改配置。
                </ThemedText>
              ) : null}
            </View>
          )}
        </BottomSheet>
      ) : null}
    </>
  );
}

const styles = StyleSheet.create({
  backBtn: {
    width: 40,
    height: 40,
    alignItems: 'center',
    justifyContent: 'center',
    borderRadius: Radii.control,
  },
  list: {
    gap: 12,
  },
  card: {
    borderRadius: Radii.card,
    borderWidth: 1,
    padding: 16,
    gap: 10,
  },
  cardTop: {
    flexDirection: 'row',
    alignItems: 'flex-start',
    justifyContent: 'space-between',
    gap: 10,
  },
  cardTitleWrap: {
    flex: 1,
    gap: 2,
  },
  cardFooter: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingTop: 4,
  },
  centerBox: {
    paddingVertical: 32,
    alignItems: 'center',
    gap: 10,
  },
  form: {
    gap: 14,
    paddingBottom: 16,
  },
  metaStrip: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 10,
  },
  field: {
    gap: 6,
  },
  input: {
    borderWidth: 1,
    borderRadius: Radii.control,
    paddingHorizontal: 12,
    paddingVertical: 10,
    fontSize: 15,
  },
  multiline: {
    minHeight: 88,
    textAlignVertical: 'top',
  },
  multilineSmall: {
    minHeight: 64,
    textAlignVertical: 'top',
  },
  switchRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 12,
    borderWidth: 1,
    borderRadius: Radii.control,
    padding: 12,
  },
  switchText: {
    flex: 1,
    gap: 2,
  },
  conflictActions: {
    gap: 8,
  },
});
