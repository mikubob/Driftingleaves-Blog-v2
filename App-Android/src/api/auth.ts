import Constants from 'expo-constants';

import { apiBaseUrl, nativeSession, parseReply, SessionError, type Identity, type SessionResource } from '@/lib/api-client';

export type Captcha = { captchaId: string; imageBase64: string; expiresIn: number };
export type User = { userId: string; username: string; nickname: string | null };
export type Capabilities = {
  roleCodes: string[];
  permissionCodes: string[];
  dataScopes: Record<string, 'ALL' | 'SELF'>;
};
export type Menu = { menuCode: string; menuType: string; isVisible: number; children: Menu[] | null };
type Resources = { me: User; capabilities: Capabilities; menus: Menu[] };

export async function readIdentity() {
  return nativeSession().identity(apiBaseUrl, __DEV__ ? Constants.expoConfig?.hostUri ?? null : null);
}

export async function getCaptcha() {
  const { data } = parseReply<Captcha>(await nativeSession().captcha(apiBaseUrl));
  if (!data?.captchaId || !data.imageBase64?.startsWith('data:image/png;base64,') || data.expiresIn <= 0) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

export async function login(generation: string, username: string, password: string, captchaId: string, code: string) {
  const { data } = parseReply<Identity>(await nativeSession().login(apiBaseUrl, generation, username, password, captchaId, code));
  if (!data?.userId) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

export async function readResource<K extends SessionResource>(generation: string, resource: K) {
  const { data, revision } = parseReply<Resources[K]>(await nativeSession().read(apiBaseUrl, generation, resource));
  if (!data) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { data, revision };
}

export async function logout(generation: string) {
  parseReply(await nativeSession().logout(apiBaseUrl, generation));
}
