import { requireNativeModule } from 'expo';
import Constants from 'expo-constants';

import type { ReviewQueue } from '@/constants/review-queues';

export const apiBaseUrl: string = Constants.expoConfig?.extra?.apiBaseUrl ?? '';

export type Identity = { generation: string; userId: string | null };

export type SessionResource = 'me' | 'capabilities' | 'menus';
type ReviewResource = `review/${ReviewQueue}?page=${number}`;
type ReviewDetailResource = `review/${ReviewQueue}/${string}`;
type ArticleResource = `articles/${string}` | `${'categories' | 'tags'}?page=${number}&pageSize=100`;

type Reply<T> = { status: number; code: string; data?: T; revision?: string; retryAfter?: number };

type NativeMobileSession = {
  takeColdWidgetTarget(): { target: string; generation: string } | null;
  summaryState(generation: string): Promise<string>;
  refreshSummary(generation: string): Promise<string>;
  setWidgetNumbers(generation: string, show: boolean): Promise<void>;
  setReviewReminder(generation: string, queue: ReviewQueue, enabled: boolean): Promise<string>;
  identity(baseUrl: string, developmentHost: string | null): Promise<Identity>;
  captcha(baseUrl: string): Promise<string>;
  login(baseUrl: string, generation: string, username: string, password: string, captchaId: string, code: string): Promise<string>;
  read(baseUrl: string, generation: string, resource: SessionResource | ReviewResource | ReviewDetailResource | ArticleResource): Promise<string>;
  readArticles(baseUrl: string, generation: string, page: number, status: number | null, keyword: string): Promise<string>;
  saveArticle(baseUrl: string, generation: string, id: string | null, revision: string | null, body: string): Promise<string>;
  publishArticle(baseUrl: string, generation: string, id: string, revision: string): Promise<string>;
  pickArticleImage(generation: string): Promise<string | null>;
  uploadArticleImage(baseUrl: string, generation: string, uri: string, cover: boolean): Promise<string>;
  readArticleImage(baseUrl: string, generation: string, id: string, fileId: string): Promise<string>;
  submitReview(baseUrl: string, generation: string, queue: ReviewQueue, id: string, revision: string, status: number): Promise<string>;
  replyToMessage(baseUrl: string, generation: string, id: string, content: string): Promise<string>;
  logout(baseUrl: string, generation: string): Promise<string>;
};

/** 网络请求和凭据由 Android 会话模块处理，供前台和后台任务共用。 */
export function nativeSession() {
  return requireNativeModule<NativeMobileSession>('MobileSession');
}

export class SessionError extends Error {
  constructor(public code: string, public retryAfter?: number, public status?: number) {
    super(code);
  }
}

export function parseReply<T>(json: string, expected = 200) {
  const reply = JSON.parse(json) as Reply<T>;
  if (reply.status !== expected || reply.code !== 'OK') {
    throw new SessionError(reply.code, reply.retryAfter, reply.status);
  }
  return reply;
}

export function isSessionEnded(error: unknown) {
  return error instanceof SessionError && ['UNAUTHENTICATED', 'ACCOUNT_DISABLED', 'SESSION_ACCOUNT_CHANGED'].includes(error.code);
}

export function sessionErrorText(error: unknown, fallback: string) {
  if (!(error instanceof SessionError)) {
    return fallback;
  }

  switch (error.code) {
    case 'AUTH_FAILED':
      return '用户名或密码错误';
    case 'CAPTCHA_INVALID':
      return '验证码错误或已过期，请使用新验证码';
    case 'FORBIDDEN':
      return '此账号暂无后台访问权限';
    case 'ACCOUNT_DISABLED':
      return '此账号已停用';
    case 'NETWORK':
      return '暂时无法连接服务器，请检查网络后重试';
    case 'SERVICE_UNAVAILABLE':
      return '服务暂时不可用，请稍后重试';
    default:
      return error.retryAfter ? `请求过于频繁，请在 ${error.retryAfter} 秒后重试` : fallback;
  }
}
