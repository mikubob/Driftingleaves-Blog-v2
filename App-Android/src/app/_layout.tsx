import { DarkTheme, DefaultTheme, router, Stack, ThemeProvider } from 'expo-router';
import * as SplashScreen from 'expo-splash-screen';
import { StatusBar } from 'expo-status-bar';
import { useEffect, useState } from 'react';
import { Platform, StyleSheet } from 'react-native';
import { GestureHandlerRootView } from 'react-native-gesture-handler';
import { ReduceMotion, ReducedMotionConfig } from 'react-native-reanimated';

import { takeColdWidgetTarget } from '@/api/summary';
import { AnimatedSplashOverlay } from '@/components/animated-icon';
import { Colors } from '@/constants/theme';
import { AppearanceProvider, useAppearance } from '@/hooks/use-theme';
import { setNavigationBarDarkMode } from '../../modules/app-build-info';
import {
  canBrowseArticles,
  canBrowseCategories,
  canBrowseConfigs,
  canBrowseExperiences,
  canBrowseFiles,
  canBrowseLinks,
  canBrowseMusic,
  canBrowseOwnerProfile,
  canBrowsePageViews,
  canBrowseReview,
  canBrowseSkills,
  canBrowseSocials,
  canBrowseStatistics,
  canBrowseSubscriptions,
  canBrowseTags,
  canBrowseVisitors,
  SessionProvider,
  useSession,
} from '@/session/session';

SplashScreen.preventAutoHideAsync();

export const unstable_settings = { initialRouteName: '(tabs)' };

const NavThemes = {
  light: {
    ...DefaultTheme,
    colors: {
      ...DefaultTheme.colors,
      primary: Colors.light.text,
      background: Colors.light.background,
      card: Colors.light.surface,
      text: Colors.light.text,
      border: Colors.light.border,
      notification: Colors.light.badgeRed,
    },
  },
  dark: {
    ...DarkTheme,
    colors: {
      ...DarkTheme.colors,
      primary: Colors.dark.text,
      background: Colors.dark.background,
      card: Colors.dark.surface,
      text: Colors.dark.text,
      border: Colors.dark.border,
      notification: Colors.dark.badgeRed,
    },
  },
};

/**
 * 应用根布局
 * 为路由栈提供会话和导航主题，启动时显示过渡层。
 */
export default function RootLayout() {
  return (
    <GestureHandlerRootView style={styles.root}>
      <ReducedMotionConfig mode={ReduceMotion.Never} />
      <AppearanceProvider>
        <ThemedRoutes />
      </AppearanceProvider>
    </GestureHandlerRootView>
  );
}

function ThemedRoutes() {
  const { scheme } = useAppearance();
  const [splashVisible, setSplashVisible] = useState(true);
  const useLightSystemIcons = splashVisible || Colors[scheme].isDark;
  useEffect(() => {
    if (Platform.OS === 'android') {
      void setNavigationBarDarkMode(useLightSystemIcons);
    }
  }, [useLightSystemIcons]);

  return (
    <ThemeProvider value={NavThemes[scheme]}>
      <StatusBar style={useLightSystemIcons ? 'light' : 'dark'} />
      <AnimatedSplashOverlay visible={splashVisible} onVisibilityChange={setSplashVisible} />
      <SessionProvider>
        <SessionRoutes backgroundColor={Colors[scheme].background} />
      </SessionProvider>
    </ThemeProvider>
  );
}

const styles = StyleSheet.create({
  root: { flex: 1 },
});

/** 按当前登录态与页面访问权限保护全量路由栈，并处理开发态小组件冷启动跳转。 */
function SessionRoutes({ backgroundColor }: { backgroundColor: string }) {
  const { state } = useSession();
  const phase = state.phase;
  useEffect(() => {
    if (!__DEV__ || (phase !== 'ready' && phase !== 'login')) return;
    const destination = takeColdWidgetTarget();
    if (destination) {
      router.replace({ pathname: '/widget-entry', params: destination });
    }
  }, [phase]);
  const account = state.phase === 'ready' ? state.account : null;
  return (
    <Stack screenOptions={{ headerShown: false, contentStyle: { backgroundColor } }}>
      <Stack.Screen name="widget-entry" />
      <Stack.Protected guard={!account}>
        <Stack.Screen name="login" />
      </Stack.Protected>
      <Stack.Protected guard={!!account}>
        <Stack.Screen name="(tabs)" />
      </Stack.Protected>
      <Stack.Protected guard={!!account && (canBrowseReview(account, 'comments') || canBrowseReview(account, 'messages'))}>
        <Stack.Screen name="review-detail" />
      </Stack.Protected>
      <Stack.Protected guard={!!account && canBrowseArticles(account)}>
        <Stack.Screen name="article-editor" />
      </Stack.Protected>
      <Stack.Protected guard={!!account && canBrowseCategories(account)}>
        <Stack.Screen name="categories" />
      </Stack.Protected>
      <Stack.Protected guard={!!account && canBrowseTags(account)}>
        <Stack.Screen name="tags" />
      </Stack.Protected>
      <Stack.Protected guard={!!account && canBrowseLinks(account)}>
        <Stack.Screen name="links" />
      </Stack.Protected>
      <Stack.Protected guard={!!account && canBrowseFiles(account)}>
        <Stack.Screen name="files" />
      </Stack.Protected>
      <Stack.Protected guard={!!account && canBrowseMusic(account)}>
        <Stack.Screen name="music" />
      </Stack.Protected>
      <Stack.Protected guard={!!account && canBrowseSubscriptions(account)}>
        <Stack.Screen name="subscriptions" />
      </Stack.Protected>
      <Stack.Protected guard={!!account && canBrowseConfigs(account)}>
        <Stack.Screen name="configs" />
      </Stack.Protected>
      <Stack.Protected guard={!!account && canBrowseOwnerProfile(account)}>
        <Stack.Screen name="owner-profile" />
      </Stack.Protected>
      <Stack.Protected guard={!!account && canBrowseSocials(account)}>
        <Stack.Screen name="socials" />
      </Stack.Protected>
      <Stack.Protected guard={!!account && canBrowseExperiences(account)}>
        <Stack.Screen name="experiences" />
      </Stack.Protected>
      <Stack.Protected guard={!!account && canBrowseSkills(account)}>
        <Stack.Screen name="skills" />
      </Stack.Protected>
      <Stack.Protected guard={!!account && canBrowseStatistics(account)}>
        <Stack.Screen name="statistics" />
      </Stack.Protected>
      <Stack.Protected guard={!!account && canBrowseVisitors(account)}>
        <Stack.Screen name="visitors" />
      </Stack.Protected>
      <Stack.Protected guard={!!account && canBrowsePageViews(account)}>
        <Stack.Screen name="page-views" />
      </Stack.Protected>
      <Stack.Protected guard={!!account}>
        <Stack.Screen name="manage" />
        <Stack.Screen name="account-settings" />
      </Stack.Protected>
    </Stack>
  );
}
