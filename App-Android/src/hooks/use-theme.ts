import { createContext, createElement, use, useEffect, useState, type ReactNode } from 'react';
import { Platform, useColorScheme } from 'react-native';

import { Colors } from '@/constants/theme';

import { getThemePreference, setThemePreference } from '../../modules/app-build-info';

export type ThemePreference = 'system' | 'light' | 'dark';

const AppearanceContext = createContext<{
  preference: ThemePreference;
  scheme: 'light' | 'dark';
  changePreference: (value: ThemePreference) => Promise<void>;
} | null>(null);
const storageKey = 'app-appearance';

/**
 * 应用外观管理
 * 读取本机偏好，选择跟随系统时响应系统明暗模式变化。
 */
export function AppearanceProvider({ children }: { children: ReactNode }) {
  const systemScheme = useColorScheme();
  const [preference, setPreference] = useState<ThemePreference | null>(null);

  useEffect(() => {
    let active = true;
    async function loadPreference() {
      try {
        const saved = Platform.OS === 'web'
          ? globalThis.localStorage.getItem(storageKey)
          : await getThemePreference();
        if (active) setPreference(saved === 'light' || saved === 'dark' ? saved : 'system');
      } catch {
        if (active) setPreference('system');
      }
    }
    void loadPreference();
    return () => { active = false; };
  }, []);

  async function changePreference(value: ThemePreference) {
    if (Platform.OS === 'web') {
      globalThis.localStorage.setItem(storageKey, value);
    } else {
      await setThemePreference(value);
    }
    setPreference(value);
  }

  if (preference === null) return null;
  const scheme = preference === 'system' ? systemScheme ?? 'light' : preference;
  return createElement(AppearanceContext.Provider, {
    value: { preference, scheme, changePreference },
  }, children);
}

/** 读取当前外观偏好和切换方法，必须在外观提供组件内调用。 */
export function useAppearance() {
  const appearance = use(AppearanceContext);
  if (!appearance) throw new Error('AppearanceProvider is required');
  return appearance;
}

/** 按当前生效的明暗模式选择组件色板。 */
export function useTheme() {
  return Colors[useAppearance().scheme];
}
