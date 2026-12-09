import { apiBaseUrl, nativeSession, parseReply } from '@/lib/api-client';

/** 判断深链地址是否匹配当前站点的浏览器授权回跳地址。 */
export function isBrowserCallback(url: string) {
  if (!apiBaseUrl) return false;
  const origin = apiBaseUrl.replace(/\/$/, '');
  const callback = origin.startsWith('http://127.0.0.1:')
    ? 'driftingleaves-admin-dev:///mobile/complete'
    : `${origin}/mobile/complete`;
  return url.split('#', 1)[0] === callback;
}

/** 将浏览器回跳 URL 交由原生层核对 state 并确认第三方绑定。 */
export async function finishBrowserAuthorization(url: string) {
  const { data } = parseReply<{ result: 'cancelled' | 'bound'; generation?: string }>(
    await nativeSession().finishBrowserAuthorization(apiBaseUrl, url)
  );
  return data;
}
