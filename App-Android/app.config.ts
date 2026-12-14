/// <reference types="node" />

import type { ConfigContext } from 'expo/config';
import { AndroidConfig, withAndroidManifest, withAndroidStyles, withDangerousMod } from 'expo/config-plugins';
import { copyFileSync, mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

import appJson from './app.json';

/** 按构建变体（开发/内部/正式）生成 Expo Android 应用配置、App Links 与测试证书注入规则。 */
export default function configureApp({ config }: ConfigContext) {
  // 1. 解析构建变体与站点地址，内部包和正式包强制使用 HTTPS。
  const variant = process.env.DL_ANDROID_VARIANT?.trim() || 'development';
  const internal = variant === 'internal';
  const release = variant === 'release';
  const apiBaseUrl = process.env.EXPO_PUBLIC_API_BASE_URL?.trim() || undefined;
  const fixtureCertificate = process.env.DL_ANDROID_FIXTURE_CERT;
  const site = apiBaseUrl ? new URL(apiBaseUrl) : undefined;
  if ((internal || release) && (!apiBaseUrl || new URL(apiBaseUrl).protocol !== 'https:')) {
    throw new Error(`${release ? '正式包' : '内部包'}需要 HTTPS 站点地址`);
  }

  // 2. 配置共享的 HTTPS 回调 intentFilter 与运行环境扩展字段。
  const { splashBackgroundColor } = appJson.expo.extra;
  const appConfig = withAndroidStyles({
    ...config,
    name: config.name ?? appJson.expo.name,
    slug: config.slug ?? appJson.expo.slug,
    plugins: [
      ...config.plugins ?? [],
      ['expo-splash-screen', { backgroundColor: splashBackgroundColor, image: './assets/images/splash-icon.png', imageWidth: 96 }],
    ],
    android: {
      ...config.android,
      adaptiveIcon: { ...config.android?.adaptiveIcon, backgroundColor: splashBackgroundColor },
      intentFilters: site?.protocol === 'https:' ? [{
        action: 'VIEW' as const,
        autoVerify: true,
        data: [{ scheme: 'https', host: site.hostname, path: '/mobile/complete' }],
        category: ['BROWSABLE', 'DEFAULT'],
      }] : config.android?.intentFilters,
    },
    extra: {
      ...config.extra,
      environment: variant,
      apiBaseUrl,
    },
  }, (mod) => {
    for (const name of ['android:windowLightStatusBar', 'android:windowLightNavigationBar']) {
      mod.modResults = AndroidConfig.Styles.assignStylesValue(mod.modResults, {
        add: true,
        name,
        value: 'false',
        parent: { name: 'Theme.App.SplashScreen' },
      });
    }
    return mod;
  });

  // 3. 正式包返回正式包名与版本号，禁止注入本地测试证书。
  if (release) {
    if (fixtureCertificate) throw new Error('正式包禁止注入本地测试证书');
    const envCode = Number.parseInt(process.env.DL_ANDROID_VERSION_CODE ?? '', 10);
    const versionCode = Number.isInteger(envCode) && envCode > 0 ? envCode : appJson.expo.android.versionCode;
    return {
      ...appConfig,
      name: '漂流叶后台',
      slug: 'drifting-leaves-admin',
      scheme: 'driftingleaves-admin',
      android: { ...appConfig.android, package: 'xyz.driftingleaves.admin', versionCode },
    };
  }

  // 4. 内部包按需配置独立包名及回环验收站点的信任锚证书。
  if (!internal && !fixtureCertificate) return appConfig;
  if (!internal || !apiBaseUrl) throw new Error('隔离证书仅用于内部包');

  const internalConfig = {
    ...appConfig,
    name: '漂流叶后台（内部）',
    slug: 'drifting-leaves-admin-internal',
    scheme: 'driftingleaves-admin-internal',
    android: { ...appConfig.android, package: 'xyz.driftingleaves.admin.internal', versionCode: 4 },
  };
  if (!fixtureCertificate) return internalConfig;
  if (new URL(apiBaseUrl).hostname !== '127.0.0.1') {
    throw new Error('隔离证书仅用于内部包的回环站点');
  }

  // 为回环验收站点添加独立信任锚，其他站点继续使用 Android 的默认证书链。
  const manifestConfig = withAndroidManifest(internalConfig, (mod) => {
    AndroidConfig.Manifest.getMainApplicationOrThrow(mod.modResults).$['android:networkSecurityConfig'] =
      '@xml/internal_network_security';
    return mod;
  });
  return withDangerousMod(manifestConfig, ['android', (mod) => {
    const resources = join(mod.modRequest.platformProjectRoot, 'app', 'src', 'main', 'res');
    mkdirSync(join(resources, 'raw'), { recursive: true });
    mkdirSync(join(resources, 'xml'), { recursive: true });
    copyFileSync(fixtureCertificate, join(resources, 'raw', 'internal_fixture_ca.pem'));
    writeFileSync(join(resources, 'xml', 'internal_network_security.xml'), `<?xml version="1.0" encoding="utf-8"?>
<network-security-config>
  <domain-config cleartextTrafficPermitted="false">
    <domain includeSubdomains="false">127.0.0.1</domain>
    <trust-anchors>
      <certificates src="@raw/internal_fixture_ca" />
    </trust-anchors>
  </domain-config>
</network-security-config>
`);
    return mod;
  }]);
}
