/// <reference types="node" />

import type { ConfigContext } from 'expo/config';
import { AndroidConfig, withAndroidManifest, withDangerousMod } from 'expo/config-plugins';
import { copyFileSync, mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

export default function configureApp({ config }: ConfigContext) {
  const variant = process.env.DL_ANDROID_VARIANT?.trim() || 'development';
  const internal = variant === 'internal';
  const release = variant === 'release';
  const apiBaseUrl = process.env.EXPO_PUBLIC_API_BASE_URL?.trim() || undefined;
  const fixtureCertificate = process.env.DL_ANDROID_FIXTURE_CERT;
  if ((internal || release) && (!apiBaseUrl || new URL(apiBaseUrl).protocol !== 'https:')) {
    throw new Error(`${release ? '正式包' : '内部包'}需要 HTTPS 站点地址`);
  }

  const appConfig = {
    ...config,
    extra: {
      ...config.extra,
      environment: variant,
      apiBaseUrl,
    },
  };

  if (release) {
    if (fixtureCertificate) throw new Error('正式包禁止注入本地测试证书');
    const envCode = Number.parseInt(process.env.DL_ANDROID_VERSION_CODE ?? '', 10);
    const versionCode = Number.isInteger(envCode) && envCode > 0 ? envCode : 1;
    return {
      ...appConfig,
      name: '漂流叶后台',
      slug: 'drifting-leaves-admin',
      scheme: 'driftingleaves-admin',
      android: { ...config.android, package: 'xyz.driftingleaves.admin', versionCode },
    };
  }

  if (!internal && !fixtureCertificate) return appConfig;
  if (!internal || !apiBaseUrl) throw new Error('隔离证书仅用于内部包');

  const internalConfig = {
    ...appConfig,
    name: '漂流叶后台（内部）',
    slug: 'drifting-leaves-admin-internal',
    scheme: 'driftingleaves-admin-internal',
    android: { ...config.android, package: 'xyz.driftingleaves.admin.internal', versionCode: 4 },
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
