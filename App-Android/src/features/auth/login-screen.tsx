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

import { getCaptcha, type Captcha } from '@/api/auth';
import { BrandMark } from '@/components/brand-mark';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { ThemedText } from '@/components/themed-text';
import { ToastPill } from '@/components/toast-pill';
import { cardShadow, Fonts, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { apiBaseUrl, SessionError, sessionErrorText } from '@/lib/api-client';
import { useSession } from '@/session/session';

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

function LoginForm({ initialNotice }: { initialNotice?: string }) {
  const colors = useTheme();
  const { signIn } = useSession();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [code, setCode] = useState('');
  const [focused, setFocused] = useState<'username' | 'password' | 'captcha' | null>(null);
  const [captcha, setCaptcha] = useState<(Captcha & { expiresAt: number }) | null>(null);
  const [busy, setBusy] = useState<'captcha' | 'login' | null>(null);
  const pending = useRef(false);
  const [field, setField] = useState<'username' | 'password' | 'captcha' | null>(null);
  const [notice, setNotice] = useState(initialNotice);
  const [retryAt, setRetryAt] = useState(0);
  const [now, setNow] = useState(Date.now);
  const remaining = Math.max(0, Math.ceil((retryAt - now) / 1000));

  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(() => setNotice(undefined), 5000);
    return () => clearTimeout(timer);
  }, [notice]);

  useEffect(() => {
    if (!remaining) return;
    const timer = setTimeout(() => setNow(Date.now()), 1000);
    return () => clearTimeout(timer);
  }, [remaining, now]);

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
      setNotice(sessionErrorText(error, '验证码加载失败，点击重试'));
    }
  }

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

  async function submit() {
    if (pending.current || Date.now() < retryAt) return;
    if (!/^[A-Za-z0-9_]{3,64}$/.test(username.trim())) {
      setField('username');
      return;
    }
    if (!password) {
      setField('password');
      return;
    }
    if (!captcha || Date.now() >= captcha.expiresAt) {
      setNotice('请使用新验证码');
      await reloadCaptcha();
      return;
    }
    if (!/^[0-9]{6}$/.test(code)) {
      setField('captcha');
      return;
    }

    pending.current = true;
    setField(null);
    setBusy('login');
    Keyboard.dismiss();
    try {
      await signIn(username.trim(), password, captcha.captchaId, code);
    } catch (error) {
      setNotice(sessionErrorText(error, '登录失败，请重试'));
      if (error instanceof SessionError && error.retryAfter) {
        setCode('');
        setCaptcha(null);
        setRetryAt(Date.now() + error.retryAfter * 1000);
        setNow(Date.now());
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

  function inputBorder(name: 'username' | 'password' | 'captcha') {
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

            <View style={styles.fields}>
              <View style={styles.fieldGroup}>
                <ThemedText type="caption" themeColor="textSecondary" style={styles.label}>
                  用户名
                </ThemedText>
                <View
                  style={[
                    styles.inputBox,
                    { backgroundColor: colors.surface, borderColor: inputBorder('username') },
                  ]}>
                  <SymbolView
                    name={{ ios: 'person', android: 'person' }}
                    size={17}
                    tintColor={focused === 'username' ? colors.text : colors.textMuted}
                    accessible={false}
                  />
                  <TextInput
                    accessibilityLabel="用户名"
                    placeholder="请输入用户名"
                    placeholderTextColor={colors.textMuted}
                    autoComplete="username"
                    autoCapitalize="none"
                    autoCorrect={false}
                    editable={busy !== 'login'}
                    maxLength={64}
                    value={username}
                    onFocus={() => setFocused('username')}
                    onBlur={() => setFocused((current) => (current === 'username' ? null : current))}
                    onChangeText={(text) => {
                      setUsername(text);
                      if (field === 'username') setField(null);
                    }}
                    style={[styles.input, { color: colors.text }]}
                  />
                </View>
                {field === 'username' && <FieldError>请输入 3～64 位字母、数字或下划线</FieldError>}
              </View>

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
                    editable={busy !== 'login'}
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
                {field === 'password' && <FieldError>请输入密码</FieldError>}
              </View>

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
                      editable={busy !== 'login'}
                      onFocus={() => setFocused('captcha')}
                      onBlur={() => setFocused((current) => (current === 'captcha' ? null : current))}
                      onSubmitEditing={submit}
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
            </View>

            <ActionButton
              label={busy === 'login' ? '登录中…' : remaining ? `${remaining} 秒后重试` : '登录'}
              loading={busy === 'login'}
              disabled={captchaDisabled}
              onPress={submit}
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
      <ToastPill message={notice} tone="error" />
    </SafeAreaView>
  );
}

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
