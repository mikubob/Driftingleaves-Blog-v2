import { Image } from 'expo-image';
import { SymbolView } from 'expo-symbols';
import { useEffect, useRef, useState } from 'react';
import {
  ActivityIndicator,
  Keyboard,
  KeyboardAvoidingView,
  Pressable,
  ScrollView,
  StyleSheet,
  TextInput,
  useColorScheme,
  View,
} from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { getCaptcha, sendLoginEmailCode, type Captcha } from '@/api/auth';
import { BrandMark } from '@/components/brand-mark';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { SegmentedControl } from '@/components/segmented-control';
import { ThemedText } from '@/components/themed-text';
import { ToastPill } from '@/components/toast-pill';
import { cardShadow, Fonts, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { apiBaseUrl, SessionError, sessionErrorText } from '@/lib/api-client';
import { useSession } from '@/session/session';

/** 登录与会话恢复入口：按会话阶段展示登录表单、恢复加载态或重试卡片。 */
export default function LoginScreen() {
  const { state, restore, signOut } = useSession();
  const colors = useTheme();
  const isDark = useColorScheme() === 'dark';

  if (state.phase === 'login') {
    return <LoginForm key={state.generation} initialNotice={state.notice} />;
  }
  if (state.phase === 'ready') return null;

  return (
    <SafeAreaView style={[styles.center, { backgroundColor: colors.background }]}>
      <BrandMark size={54} />
      {state.phase === 'loading' ? (
        <View style={styles.restoreLoading}>
          <ActivityIndicator accessibilityLabel="正在恢复会话" color={colors.text} />
        </View>
      ) : (
        <View
          style={[
            styles.retryCard,
            { backgroundColor: colors.surface, borderColor: colors.hairline },
            cardShadow(isDark),
          ]}>
          <ThemedText accessibilityRole="alert" style={styles.centerText}>
            {state.message}
          </ThemedText>
          <View style={styles.retryActions}>
            <ActionButton label="重试" onPress={() => void restore()} style={styles.retryBtn} />
            {state.generation && (
              <ActionButton
                label="切换账号"
                variant="secondary"
                onPress={() => void signOut()}
                style={styles.retryBtn}
              />
            )}
          </View>
        </View>
      )}
    </SafeAreaView>
  );
}

type LoginMode = 'password' | 'email';
type LoginField = 'account' | 'password' | 'captcha' | 'emailCode';

/** 使用用户名密码或邮箱验证码登录。 */
function LoginForm({ initialNotice }: { initialNotice?: string }) {
  const colors = useTheme();
  const { signIn } = useSession();
  const [mode, setMode] = useState<LoginMode>('password');
  const emailMode = mode === 'email';
  const accountLabel = emailMode ? '邮箱' : '用户名';
  const [username, setUsername] = useState('');
  const [email, setEmail] = useState('');
  const [emailCode, setEmailCode] = useState('');
  const [sendAgainAt, setSendAgainAt] = useState(0);
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [code, setCode] = useState('');
  const [focused, setFocused] = useState<LoginField | null>(null);
  const [captcha, setCaptcha] = useState<(Captcha & { expiresAt: number }) | null>(null);
  const [busy, setBusy] = useState<'captcha' | 'login' | 'send' | null>(null);
  const pending = useRef(false);
  const [field, setField] = useState<LoginField | null>(null);
  const [notice, setNotice] = useState<{ message: string; tone: 'error' | 'success' } | undefined>(
    initialNotice ? { message: initialNotice, tone: 'error' } : undefined
  );
  const [retryAt, setRetryAt] = useState(0);
  const [now, setNow] = useState(Date.now);
  const sendRemaining = Math.max(0, Math.ceil((sendAgainAt - now) / 1000));
  const remaining = Math.max(0, Math.ceil((retryAt - now) / 1000));

  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(() => setNotice(undefined), 5000);
    return () => clearTimeout(timer);
  }, [notice]);

  useEffect(() => {
    if (!remaining && !sendRemaining) return;
    const timer = setTimeout(() => setNow(Date.now()), 1000);
    return () => clearTimeout(timer);
  }, [remaining, sendRemaining, now]);

  /** 拉取新的图形验证码，并在限流时记录重试冷却时间。 */
  async function refreshCaptcha() {
    setCode('');
    setCaptcha(null);
    try {
      const next = await getCaptcha();
      setCaptcha({ ...next, expiresAt: Date.now() + next.expiresIn * 1000 });
    } catch (error) {
      if (error instanceof SessionError && error.retryAfter) {
        setRetryAt(Date.now() + error.retryAfter * 1000);
        setNow(Date.now());
      }
      setNotice({ message: sessionErrorText(error, '验证码加载失败，点击重试'), tone: 'error' });
    }
  }

  /** 手动或初始刷新验证码，防止并发重复请求。 */
  async function reloadCaptcha() {
    if (pending.current || Date.now() < retryAt) return;
    pending.current = true;
    setField(null);
    setBusy('captcha');
    try {
      await refreshCaptcha();
    } finally {
      pending.current = false;
      setBusy(null);
    }
  }

  useEffect(() => {
    void reloadCaptcha();
    // 登录表单初次打开时取图，后续由点击刷新或登录提交触发。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  function utf8ByteLength(value: string) {
  let bytes = 0;
  for (const ch of value) {
    const codePoint = ch.codePointAt(0) ?? 0;
    bytes += codePoint <= 0x7f ? 1 : codePoint <= 0x7ff ? 2 : codePoint <= 0xffff ? 3 : 4;
  }
  return bytes;
}

/** 校验表单，发送邮箱验证码或提交登录。每次请求使用一张图形验证码。 */
  async function run(action: 'login' | 'send') {
    if (pending.current || (action === 'login' && Date.now() < retryAt)) return;
    if (action === 'send' && Date.now() < sendAgainAt) return;
    const address = email.trim();
    const validAccount = emailMode
      ? address.length <= 254 && /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(address)
      : /^[A-Za-z0-9_]{3,64}$/.test(username.trim());
    if (!validAccount) {
      setField('account');
      return;
    }
    if (!emailMode) {
      const passwordChars = Array.from(password).length;
      if (!password || passwordChars < 8 || passwordChars > 64 || utf8ByteLength(password) > 72) {
        setField('password');
        return;
      }
    }
    if (!captcha || Date.now() >= captcha.expiresAt) {
      setNotice({ message: '请使用新验证码', tone: 'error' });
      await reloadCaptcha();
      return;
    }
    if (!/^[0-9]{6}$/.test(code)) {
      setField('captcha');
      return;
    }
    if (emailMode && action === 'login' && !/^[0-9]{6}$/.test(emailCode)) {
      setField('emailCode');
      return;
    }

    pending.current = true;
    setField(null);
    setBusy(action);
    Keyboard.dismiss();
    try {
      if (action === 'send') {
        await sendLoginEmailCode(address, captcha.captchaId, code);
        setEmailCode('');
        const sentAt = Date.now();
        setSendAgainAt(sentAt + 60_000);
        setNow(sentAt);
        setNotice({ message: '邮件已发送，请填写邮件验证码和新图形验证码', tone: 'success' });
        await refreshCaptcha();
      } else {
        const credentials = emailMode ? { email: address, emailCode } : { username: username.trim(), password };
        await signIn(credentials, captcha.captchaId, code);
      }
    } catch (error) {
      const message = sessionErrorText(error, action === 'send' ? '发送验证码失败，请重试' : '登录失败，请重试');
      setNotice({ message, tone: 'error' });
      if (error instanceof SessionError && error.retryAfter) {
        const limitedAt = Date.now();
        if (action === 'send') {
          setSendAgainAt(limitedAt + error.retryAfter * 1000);
          setNow(limitedAt);
          await refreshCaptcha();
        } else {
          setCode('');
          setCaptcha(null);
          setRetryAt(limitedAt + error.retryAfter * 1000);
          setNow(limitedAt);
        }
      } else {
        await refreshCaptcha();
      }
    } finally {
      pending.current = false;
      setBusy(null);
    }
  }

  const captchaDisabled = busy !== null || remaining > 0;
  const host = apiBaseUrl.replace(/^https?:\/\//, '').replace(/\/$/, '');

  /** 根据校验错误与聚焦状态返回输入框边框颜色。 */
  function inputBorder(name: LoginField) {
    if (field === name) return colors.danger;
    if (focused === name) return colors.text;
    return colors.border;
  }

  return (
    <SafeAreaView style={[styles.page, { backgroundColor: colors.background }]}>
      <KeyboardAvoidingView style={styles.page} behavior="padding">
        <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={styles.scroll}>
          <View style={styles.container}>
            <View style={styles.head}>
              <BrandMark size={50} />
              <ThemedText accessibilityRole="header" type="title" style={styles.title}>
                管理控制台
              </ThemedText>
              {!!host && (
                <View style={[styles.sitePill, { backgroundColor: colors.backgroundElement }]}>
                  <View style={[styles.siteDot, { backgroundColor: colors.success }]} />
                  <ThemedText type="code" themeColor="textSecondary" numberOfLines={1} style={styles.siteText}>
                    {host}
                  </ThemedText>
                </View>
              )}
            </View>

            <SegmentedControl
              options={[
                { value: 'password', label: '账号密码' },
                { value: 'email', label: '邮箱验证码' },
              ]}
              value={mode}
              onChange={(next: LoginMode) => {
                if (pending.current || next === mode) return;
                setMode(next);
                setField(null);
                setNotice(undefined);
              }}
            />

            <View style={styles.fields}>
              <View style={styles.fieldGroup}>
                <ThemedText type="caption" themeColor="textSecondary" style={styles.label}>
                  {accountLabel}
                </ThemedText>
                <View
                  style={[
                    styles.inputBox,
                    { backgroundColor: colors.surface, borderColor: inputBorder('account') },
                  ]}>
                  <SymbolView
                    name={{ ios: 'person', android: 'person' }}
                    size={17}
                    tintColor={focused === 'account' ? colors.text : colors.textMuted}
                    accessible={false}
                  />
                  <TextInput
                    accessibilityLabel={accountLabel}
                    placeholder={emailMode ? '请输入已绑定的邮箱' : '请输入用户名'}
                    placeholderTextColor={colors.textMuted}
                    autoComplete={emailMode ? 'email' : 'username'}
                    inputMode={emailMode ? 'email' : 'text'}
                    autoCapitalize="none"
                    autoCorrect={false}
                    editable={busy === null}
                    maxLength={emailMode ? 254 : 64}
                    value={emailMode ? email : username}
                    onFocus={() => setFocused('account')}
                    onBlur={() => setFocused((current) => (current === 'account' ? null : current))}
                    onChangeText={(text) => {
                      if (emailMode) {
                        setEmail(text);
                        setEmailCode('');
                      } else {
                        setUsername(text);
                      }
                      if (field === 'account') setField(null);
                    }}
                    style={[styles.input, { color: colors.text }]}
                  />
                </View>
                {field === 'account' && (
                  <FieldError>{emailMode ? '请输入已绑定的有效邮箱' : '请输入 3～64 位字母、数字或下划线'}</FieldError>
                )}
              </View>

              {!emailMode && (
                <View style={styles.fieldGroup}>
                  <ThemedText type="caption" themeColor="textSecondary" style={styles.label}>
                    登录密码
                  </ThemedText>
                  <View
                    style={[
                      styles.inputBox,
                      { backgroundColor: colors.surface, borderColor: inputBorder('password') },
                    ]}>
                    <SymbolView
                      name={{ ios: 'lock', android: 'lock' }}
                      size={17}
                      tintColor={focused === 'password' ? colors.text : colors.textMuted}
                      accessible={false}
                    />
                    <TextInput
                      accessibilityLabel="密码"
                      placeholder="请输入登录密码"
                      placeholderTextColor={colors.textMuted}
                      autoComplete="current-password"
                      secureTextEntry={!showPassword}
                      editable={busy === null}
                      value={password}
                      onFocus={() => setFocused('password')}
                      onBlur={() => setFocused((current) => (current === 'password' ? null : current))}
                      onChangeText={(text) => {
                        setPassword(text);
                        if (field === 'password') setField(null);
                      }}
                      style={[styles.input, { color: colors.text }]}
                    />
                    <Pressable
                      accessibilityRole="button"
                      accessibilityLabel={showPassword ? '隐藏密码' : '显示密码'}
                      onPress={() => setShowPassword((value) => !value)}
                      style={styles.eyeButton}>
                      <SymbolView
                        name={
                          showPassword
                            ? { ios: 'eye.slash', android: 'visibility_off' }
                            : { ios: 'eye', android: 'visibility' }
                        }
                        size={18}
                        tintColor={colors.textMuted}
                        accessible={false}
                      />
                    </Pressable>
                  </View>
                  {field === 'password' && (
                    <FieldError>
                      {!password ? '请输入密码' : '密码需为 8～64 个字符且不超过 72 字节'}
                    </FieldError>
                  )}
                </View>
              )}

              <View style={styles.fieldGroup}>
                <ThemedText type="caption" themeColor="textSecondary" style={styles.label}>
                  图形验证码
                </ThemedText>
                <View style={styles.captchaRow}>
                  <View
                    style={[
                      styles.inputBox,
                      styles.codeBox,
                      { backgroundColor: colors.surface, borderColor: inputBorder('captcha') },
                    ]}>
                    <TextInput
                      accessibilityLabel="六位验证码"
                      placeholder="六位数字"
                      placeholderTextColor={colors.textMuted}
                      inputMode="numeric"
                      value={code}
                      editable={busy === null}
                      onFocus={() => setFocused('captcha')}
                      onBlur={() => setFocused((current) => (current === 'captcha' ? null : current))}
                      onSubmitEditing={emailMode ? undefined : () => void run('login')}
                      onChangeText={(text) => {
                        setCode(text.replace(/[^0-9]/g, '').slice(0, 6));
                        if (field === 'captcha') setField(null);
                      }}
                      style={[styles.input, styles.codeInput, { color: colors.text }]}
                    />
                  </View>
                  <PressableScale
                    accessibilityRole="button"
                    accessibilityLabel="刷新验证码"
                    disabled={captchaDisabled}
                    onPress={reloadCaptcha}
                    style={[
                      styles.captcha,
                      { backgroundColor: colors.surface, borderColor: colors.border },
                    ]}>
                    {captcha ? (
                      <Image
                        source={captcha.imageBase64}
                        style={styles.image}
                        contentFit="contain"
                        cachePolicy="none"
                      />
                    ) : busy === 'captcha' ? (
                      <ActivityIndicator color={colors.text} />
                    ) : (
                      <ThemedText type="caption" themeColor="textSecondary">
                        {remaining ? `${remaining} 秒` : '刷新验证码'}
                      </ThemedText>
                    )}
                  </PressableScale>
                </View>
                {field === 'captcha' && <FieldError>请输入六位数字</FieldError>}
              </View>
              {emailMode && (
                <View style={styles.fieldGroup}>
                  <ThemedText type="caption" themeColor="textSecondary" style={styles.label}>
                    邮箱验证码
                  </ThemedText>
                  <View style={styles.captchaRow}>
                    <View style={[
                      styles.inputBox, styles.codeBox,
                      { backgroundColor: colors.surface, borderColor: inputBorder('emailCode') },
                    ]}>
                      <TextInput
                        accessibilityLabel="邮箱验证码"
                        placeholder="邮件中的六位数字"
                        placeholderTextColor={colors.textMuted}
                        inputMode="numeric"
                        autoComplete="one-time-code"
                        value={emailCode}
                        editable={busy === null}
                        onFocus={() => setFocused('emailCode')}
                        onBlur={() => setFocused((current) => (current === 'emailCode' ? null : current))}
                        onSubmitEditing={() => void run('login')}
                        onChangeText={(text) => {
                          setEmailCode(text.replace(/[^0-9]/g, '').slice(0, 6));
                          if (field === 'emailCode') setField(null);
                        }}
                        style={[styles.input, { color: colors.text }]}
                      />
                    </View>
                    <ActionButton
                      label={sendRemaining ? `${sendRemaining} 秒后重发` : '发送验证码'}
                      variant="secondary"
                      loading={busy === 'send'}
                      disabled={captchaDisabled || sendRemaining > 0}
                      onPress={() => void run('send')}
                    />
                  </View>
                  {field === 'emailCode' && <FieldError>请输入邮件中的六位数字</FieldError>}
                </View>
              )}
            </View>

            <ActionButton
              label={busy === 'login' ? '登录中…' : remaining ? `${remaining} 秒后重试` : '登录'}
              loading={busy === 'login'}
              disabled={captchaDisabled}
              onPress={() => void run('login')}
              trailing={
                <SymbolView
                  name={{ ios: 'arrow.right', android: 'arrow_forward' }}
                  size={17}
                  tintColor={colors.textOnPrimary}
                  accessible={false}
                />
              }
              style={styles.submitButton}
            />

            <ThemedText type="caption" themeColor="textMuted" style={styles.footer}>
              © {new Date().getFullYear()} Drifting Leaves
            </ThemedText>
          </View>
        </ScrollView>
      </KeyboardAvoidingView>
      <ToastPill message={notice?.message} tone={notice?.tone} />
    </SafeAreaView>
  );
}

/** 表单字段级错误提示文本。 */
function FieldError({ children }: { children: string }) {
  return (
    <ThemedText accessibilityRole="alert" type="caption" themeColor="danger" style={styles.fieldError}>
      {children}
    </ThemedText>
  );
}

const styles = StyleSheet.create({
  page: {
    flex: 1,
  },
  center: {
    flex: 1,
    padding: 24,
    alignItems: 'center',
    justifyContent: 'center',
    gap: 20,
  },
  restoreLoading: {
    paddingTop: 4,
  },
  retryCard: {
    width: '100%',
    maxWidth: 360,
    padding: 20,
    borderRadius: Radii.card,
    borderWidth: 1,
    gap: 16,
  },
  centerText: {
    textAlign: 'center',
  },
  retryActions: {
    gap: 10,
  },
  retryBtn: {
    width: '100%',
  },
  scroll: {
    flexGrow: 1,
    justifyContent: 'center',
    alignItems: 'center',
    paddingHorizontal: 22,
    paddingVertical: 32,
  },
  container: {
    width: '100%',
    maxWidth: 380,
    gap: 22,
  },
  head: {
    gap: 12,
  },
  title: {
    marginTop: 4,
  },
  sitePill: {
    alignSelf: 'flex-start',
    maxWidth: '100%',
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
    paddingVertical: 5,
    paddingHorizontal: 10,
    borderRadius: Radii.pill,
  },
  siteDot: {
    width: 6,
    height: 6,
    borderRadius: 99,
    flexShrink: 0,
  },
  siteText: {
    flexShrink: 1,
  },
  fields: {
    gap: 14,
  },
  fieldGroup: {
    gap: 6,
  },
  label: {
    paddingLeft: 2,
  },
  inputBox: {
    minHeight: 50,
    borderRadius: Radii.control,
    borderWidth: 1,
    paddingHorizontal: 13,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
  },
  input: {
    flex: 1,
    minHeight: 48,
    fontSize: 15,
    paddingVertical: 0,
  },
  eyeButton: {
    minWidth: 48,
    minHeight: 48,
    alignItems: 'center',
    justifyContent: 'center',
    marginRight: -12,
  },
  captchaRow: {
    flexDirection: 'row',
    gap: 10,
  },
  codeBox: {
    flex: 1,
    minWidth: 0,
  },
  codeInput: {
    fontFamily: Fonts.mono,
    letterSpacing: 2,
  },
  captcha: {
    width: 120,
    minHeight: 48,
    borderRadius: Radii.control,
    borderWidth: 1,
    alignItems: 'center',
    justifyContent: 'center',
    overflow: 'hidden',
  },
  image: {
    width: '100%',
    height: 46,
  },
  fieldError: {
    paddingLeft: 2,
  },
  submitButton: {
    width: '100%',
    marginTop: 2,
  },
  footer: {
    textAlign: 'center',
    marginTop: 12,
    opacity: 0.8,
  },
});
