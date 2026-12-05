import { requireNativeModule } from 'expo';

type AppBuildInfo = {
  versionName: string;
  buildNumber: string;
};

export function getAppBuildInfo(): AppBuildInfo {
  return requireNativeModule<{ getBuildInfo(): AppBuildInfo }>('AppBuildInfo').getBuildInfo();
}
