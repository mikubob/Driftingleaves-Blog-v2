import { requireNativeModule } from 'expo';

type AppBuildInfo = {
  versionName: string;
  buildNumber: string;
};

type AppBuildInfoModule = {
  getBuildInfo(): AppBuildInfo;
  getThemePreference(): Promise<string | null>;
  setThemePreference(preference: string): Promise<void>;
  setNavigationBarDarkMode(isDark: boolean): Promise<void>;
};

export function getAppBuildInfo(): AppBuildInfo {
  return requireNativeModule<AppBuildInfoModule>('AppBuildInfo').getBuildInfo();
}

export async function getThemePreference() {
  return requireNativeModule<AppBuildInfoModule>('AppBuildInfo').getThemePreference();
}

export async function setThemePreference(preference: string) {
  await requireNativeModule<AppBuildInfoModule>('AppBuildInfo').setThemePreference(preference);
}

export function setNavigationBarDarkMode(isDark: boolean) {
  return requireNativeModule<AppBuildInfoModule>('AppBuildInfo').setNavigationBarDarkMode(isDark);
}
