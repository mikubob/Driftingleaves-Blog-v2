/**
 * 移动端认证接口
 * 原生层保管令牌，页面通过账号代次读取本人资料、权限和菜单。
 */
import Constants from 'expo-constants';

import { apiBaseUrl, isResourceId, nativeSession, parseReply, SessionError, type Identity, type SessionResource } from '@/lib/api-client';

export type Captcha = { captchaId: string; imageBase64: string; expiresIn: number };
export type User = {
  userId: string;
  username: string;
  nickname: string | null;
  email: string | null;
  avatar: string | null;
  intro: string | null;
  hasPassword: boolean;
};
export type Capabilities = {
  roleCodes: string[];
  permissionCodes: string[];
  dataScopes: Record<string, 'ALL' | 'SELF'>;
};
export type Menu = {
  menuId?: string;
  parentId?: string | null;
  menuCode: string;
  menuName?: string;
  menuType: string;
  path?: string | null;
  component?: string | null;
  icon?: string | null;
  sortOrder?: number;
  isVisible: number;
  status?: number;
  children?: Menu[] | null;
};
type Resources = { me: User; capabilities: Capabilities; menus: Menu[] };

/** 读取本机原生层保存的当前账号代次与用户 ID。 */
export async function readIdentity() {
  return nativeSession().identity(apiBaseUrl, __DEV__ ? Constants.expoConfig?.hostUri ?? null : null);
}

/** 获取手机端登录所需的图形验证码。 */
export async function getCaptcha() {
  const { data } = parseReply<Captcha>(await nativeSession().captcha(apiBaseUrl));
  if (!data?.captchaId || !data.imageBase64?.startsWith('data:image/png;base64,') || data.expiresIn <= 0) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

export type LoginCredentials =
  | { username: string; password: string }
  | { email: string; emailCode: string };

/** 使用图形验证码请求发送邮件，登录时需要重新获取图形验证码。 */
export async function sendLoginEmailCode(email: string, captchaId: string, code: string) {
  parseReply(await nativeSession().sendLoginEmailCode(apiBaseUrl, email, captchaId, code));
}

/** 使用账号密码或邮箱验证码登录，令牌由原生层加密保存。 */
export async function login(generation: string, credentials: LoginCredentials, captchaId: string, code: string) {
  const native = nativeSession();
  const response = 'email' in credentials
    ? await native.emailLogin(apiBaseUrl, generation, credentials.email, credentials.emailCode, captchaId, code)
    : await native.login(apiBaseUrl, generation, credentials.username, credentials.password, captchaId, code);
  const { data } = parseReply<Identity>(response);
  if (!isResourceId(data?.userId) || !data?.generation) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

function isCapabilities(data: Capabilities) {
  const { roleCodes, permissionCodes, dataScopes } = data;
  return Array.isArray(roleCodes) && roleCodes.every((code) => typeof code === 'string') &&
    Array.isArray(permissionCodes) && permissionCodes.every((code) => typeof code === 'string') &&
    !!dataScopes && typeof dataScopes === 'object' && !Array.isArray(dataScopes) &&
    Object.values(dataScopes).every((scope) => scope === 'ALL' || scope === 'SELF');
}

// 导航会递归读取子菜单和标题，避免损坏的节点在进入后台后才触发异常。
function isMenuTree(nodes: unknown): nodes is Menu[] {
  return Array.isArray(nodes) && nodes.every((node) =>
    typeof node?.menuType === 'string' &&
    (node.menuName == null || typeof node.menuName === 'string') &&
    (node.children == null || isMenuTree(node.children)));
}

/** 按当前账号代次读取本人资料、权限或菜单资源。 */
export async function readResource<K extends SessionResource>(generation: string, resource: K) {
  const { data } = parseReply<Resources[K]>(await nativeSession().read(apiBaseUrl, generation, resource));
  if (!data ||
      (resource === 'me' && !isResourceId((data as User).userId)) ||
      (resource === 'menus' && !isMenuTree(data)) ||
      (resource === 'capabilities' && !isCapabilities(data as Capabilities))) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { data };
}

/** 退出当前账号并清理本机凭据，同时通知服务端撤销会话。 */
export async function logout(generation: string) {
  parseReply(await nativeSession().logout(apiBaseUrl, generation));
}
