import { DarkTheme, DefaultTheme, router, Stack, ThemeProvider } from 'expo-router';
import * as SplashScreen from 'expo-splash-screen';
import { StatusBar } from 'expo-status-bar';
import { useEffect } from 'react';
import { useColorScheme } from 'react-native';

import { takeColdWidgetTarget } from '@/api/summary';
import { AnimatedSplashOverlay } from '@/components/animated-icon';
import { Colors } from '@/constants/theme';
import { canBrowseArticles, canBrowseReview, SessionProvider, useSession } from '@/session/session';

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

export default function RootLayout() {
  const colorScheme = useColorScheme();
  const appearance = colorScheme === 'dark' ? 'dark' : 'light';
  return (
    <ThemeProvider value={NavThemes[appearance]}>
      <StatusBar style={appearance === 'dark' ? 'light' : 'dark'} />
      <AnimatedSplashOverlay />
      <SessionProvider>
        <SessionRoutes backgroundColor={Colors[appearance].background} />
      </SessionProvider>
    </ThemeProvider>
  );
}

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
    </Stack>
  );
}
