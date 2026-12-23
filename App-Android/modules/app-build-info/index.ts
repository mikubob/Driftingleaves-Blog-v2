/**
 * 应用信息与外观设置
 * 通过原生模块读取安装包版本，保存主题偏好并切换系统导航栏外观。
 */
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

/** 读取当前安装包的版本名称与构建号。 */
export function getAppBuildInfo(): AppBuildInfo {
  return requireNativeModule<AppBuildInfoModule>('AppBuildInfo').getBuildInfo();
}

/** 读取本机保存的主题偏好，未设置时返回 null。 */
export async function getThemePreference() {
  return requireNativeModule<AppBuildInfoModule>('AppBuildInfo').getThemePreference();
}

/** 将用户选择的主题保存到本机。 */
export async function setThemePreference(preference: string) {
  await requireNativeModule<AppBuildInfoModule>('AppBuildInfo').setThemePreference(preference);
}

/** 让系统导航栏图标适应应用当前的明暗模式。 */
export function setNavigationBarDarkMode(isDark: boolean) {
  return requireNativeModule<AppBuildInfoModule>('AppBuildInfo').setNavigationBarDarkMode(isDark);
}
