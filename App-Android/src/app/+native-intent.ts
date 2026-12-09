import { isBrowserCallback } from '@/session/browser-authorization';

/** 授权地址交给会话入口，避免把授权码放进路由参数或导航历史。 */
export function redirectSystemPath({ path, initial }: { path: string; initial: boolean }) {
  if (!isBrowserCallback(path)) return path;
  return initial ? '/' : null;
}
