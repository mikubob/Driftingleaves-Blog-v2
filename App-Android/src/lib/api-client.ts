import { requireNativeModule } from 'expo';
import Constants from 'expo-constants';

import type { ReviewQueue } from '@/constants/review-queues';

export const apiBaseUrl: string = Constants.expoConfig?.extra?.apiBaseUrl ?? '';

export type Identity = { generation: string; userId: string | null };

export type SessionResource = 'me' | 'capabilities' | 'menus';
type ReviewResource = `review/${ReviewQueue}?page=${number}`;
type ReviewDetailResource = `review/${ReviewQueue}/${string}`;
type ArticleResource = `articles/${string}` | `${'categories' | 'tags'}?page=${number}&pageSize=100`;

type Reply<T> = { status: number; code: string; data?: T; revision?: string; retryAfter?: number; location?: string; message?: string };

type NativeMobileSession = {
  addListener(
    eventName: 'onUploadProgress',
    listener: (event: { uploadId: string; percentage: number }) => void,
  ): { remove(): void };
  addListener(
    eventName: 'onAudioEnded',
    listener: (event: { requestId: string; error?: string | null }) => void,
  ): { remove(): void };
  takeColdWidgetTarget(): { target: string; generation: string } | null;
  widgetPlacement(): { registered: boolean; pinSupported: boolean; count: number };
  requestWidgetPin(): Promise<boolean>;
  summaryState(generation: string): Promise<string>;
  refreshSummary(generation: string): Promise<string>;
  setWidgetNumbers(generation: string, show: boolean): Promise<void>;
  setReviewReminder(generation: string, queue: ReviewQueue, enabled: boolean): Promise<string>;
  identity(baseUrl: string, developmentHost: string | null): Promise<Identity>;
  captcha(baseUrl: string): Promise<string>;
  login(baseUrl: string, generation: string, username: string, password: string, captchaId: string, code: string): Promise<string>;
  sendLoginEmailCode(baseUrl: string, email: string, captchaId: string, code: string): Promise<string>;
  emailLogin(baseUrl: string, generation: string, email: string, emailCode: string, captchaId: string, code: string): Promise<string>;
  read(baseUrl: string, generation: string, resource: SessionResource | ReviewResource | ReviewDetailResource | ArticleResource): Promise<string>;
  saveArticle(baseUrl: string, generation: string, id: string | null, revision: string | null, body: string): Promise<string>;
  publishArticle(baseUrl: string, generation: string, id: string, revision: string): Promise<string>;
  pickArticleImage(generation: string): Promise<string | null>;
  uploadArticleImage(baseUrl: string, generation: string, uri: string, cover: boolean, uploadId: string): Promise<string>;
  submitReview(baseUrl: string, generation: string, queue: ReviewQueue, id: string, revision: string, status: number): Promise<string>;
  replyToMessage(baseUrl: string, generation: string, id: string, content: string): Promise<string>;
  adminRequest(
    baseUrl: string,
    generation: string,
    method: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE',
    path: string,
    bodyJson: string | null,
    revision: string | null,
  ): Promise<string>;
  pickAdminFile(generation: string, kind: 'image' | 'audio' | 'lyric' | 'any'): Promise<string | null>;
  uploadAdminFile(
    baseUrl: string,
    generation: string,
    source: string,
    endpoint: 'file' | 'display-image',
    usage: string | null,
    uploadId: string,
  ): Promise<string>;
  downloadAdminFile(baseUrl: string, generation: string, fileId: string): Promise<string>;
  saveImageToGallery(imageUrl: string, filename: string | null, generation: string | null): Promise<string>;
  playAdminFileAudio(fileId: string, generation: string, requestId: string): Promise<string>;
  playAudio(source: string, generation: string, requestId: string): Promise<string>;
  stopAudio(): Promise<string>;
  logout(baseUrl: string, generation: string): Promise<string>;
};

/** 网络请求和凭据由 Android 会话模块处理，供前台和后台任务共用。 */
export function nativeSession() {
  return requireNativeModule<NativeMobileSession>('MobileSession');
}

let nextUploadId = 0;

/** 只接收本次上传的进度，请求结束后移除监听。 */
export async function observeUpload(
  upload: (session: NativeMobileSession, uploadId: string) => Promise<string>,
  onProgress: (percentage: number) => void,
) {
  const session = nativeSession();
  const uploadId = String(++nextUploadId);
  const subscription = session.addListener('onUploadProgress', (event) => {
    if (event.uploadId === uploadId) {
      onProgress(event.percentage);
    }
  });
  try {
    return await upload(session, uploadId);
  } finally {
    subscription.remove();
  }
}

/** 表示原生会话模块返回的业务或网络异常。 */
export class SessionError extends Error {
  constructor(public code: string, public retryAfter?: number, public status?: number, public serverMessage?: string) {
    super(code);
  }
}

/** 校验数据库主键的十进制文本，拒绝前导零、数字和超出有符号 BIGINT 的值。 */
export function isResourceId(value: unknown): value is string {
  return typeof value === 'string' && /^[1-9]\d{0,18}$/.test(value) &&
    (value.length < 19 || value <= '9223372036854775807');
}

/** 当前页码受接口上限约束，总页数保持服务端的十进制字符串。 */
export function hasNextPage(page: number, totalPages: string) {
  return page < 100000 && BigInt(page) < BigInt(totalPages);
}

function validatePage(value: unknown) {
  if (!value || typeof value !== 'object' || !('records' in value)) {
    return;
  }
  const page = value as Record<string, unknown>;
  if (!Array.isArray(page.records) ||
      typeof page.page !== 'number' || !Number.isInteger(page.page) || page.page < 1 || page.page > 100000 ||
      typeof page.pageSize !== 'number' || !Number.isInteger(page.pageSize) || page.pageSize < 1 ||
      typeof page.total !== 'string' || !/^\d+$/.test(page.total) ||
      typeof page.totalPages !== 'string' || !/^\d+$/.test(page.totalPages)) {
    throw new SessionError('INVALID_RESPONSE');
  }
}

/** 解析原生响应，非法结构和业务失败分别报告，禁止把错误当成空页。 */
export function parseReply<T>(json: string, expected = 200) {
  let reply: Reply<T>;
  try {
    reply = JSON.parse(json, (key, value: unknown) => {
      if (typeof value === 'number' && /^(?:id|.*Id|.*Count|sizeBytes|totalViews)$/.test(key)) {
        throw new SessionError('INVALID_RESPONSE');
      }
      return value;
    });
  } catch (error) {
    if (error instanceof SyntaxError) {
      throw new SessionError('INVALID_RESPONSE');
    }
    throw error;
  }
  if (!reply || !Number.isInteger(reply.status) || typeof reply.code !== 'string' || !reply.code ||
      (reply.revision !== undefined && typeof reply.revision !== 'string')) {
    throw new SessionError('INVALID_RESPONSE');
  }
  if (reply.status !== expected || reply.code !== 'OK') {
    throw new SessionError(reply.code, reply.retryAfter, reply.status, reply.message);
  }
  validatePage(reply.data);
  if (reply.data && typeof reply.data === 'object' && 'items' in reply.data) {
    validatePage(reply.data.items);
  }
  return reply;
}

/** 判断错误是否意味着当前登录会话已失效、被停用或已切换账号。 */
export function isSessionEnded(error: unknown) {
  return error instanceof SessionError && (
    (error.status === 401 && error.code === 'UNAUTHENTICATED') ||
    (error.status === 403 && error.code === 'ACCOUNT_DISABLED') ||
    (error.status === 409 && error.code === 'SESSION_ACCOUNT_CHANGED')
  );
}

/** 将会话与业务错误码转换为面向用户的中文提示文案。 */
export function sessionErrorText(error: unknown, fallback: string) {
  if (!(error instanceof SessionError)) {
    return fallback;
  }

  switch (error.code) {
    case 'REQUEST_AUTH_REJECTED':
      return '当前账号仍已登录，此接口未接受手机凭据';
    case 'SESSION_CHECK_FAILED':
      return '暂时无法核实登录状态，请稍后重试';
    case 'AUTH_FAILED':
      return '用户名或密码错误';
    case 'CAPTCHA_INVALID':
      return '验证码错误或已过期，请使用新验证码';
    case 'EMAIL_CODE_INVALID':
      return '邮箱验证码错误或已过期，请重新发送';
    case 'LAST_ADMIN':
      return '系统必须保留至少一名有效管理员';
    case 'LAST_LOGIN_METHOD':
      return '至少保留一种可用登录方式';
    case 'REAUTH_REQUIRED':
      return '请重新登录，并在五分钟内完成此操作';
    case 'FORBIDDEN':
      return '此账号暂无该操作权限';
    case 'ACCOUNT_DISABLED':
      return '此账号已停用';
    case 'NOT_FOUND':
      return '目标记录不存在或无权访问';
    case 'REVISION_CONFLICT':
      return '数据已被其他人修改，请重新读取后再提交';
    case 'UNIQUE_CONFLICT':
      return '名称或 URL 标识已存在，请更换后重试';
    case 'STATE_CONFLICT':
      return '当前状态不允许此操作，请刷新后重试';
    case 'RESOURCE_IN_USE':
      return '资源仍被站内内容引用，无法删除';
    case 'DOWNLOAD_TOO_LARGE':
      return '文件超过 128 MB，无法在手机上预览';
    case 'DOWNLOAD_TIMEOUT':
      return '下载超时，请在网络稳定时重试';
    case 'DOWNLOAD_INCOMPLETE':
      return '文件未下载完整，请重试';
    case 'FILE_TOO_LARGE':
      return '文件过大，音频最大 128 MB，图片最大 10 MB，歌词最大 1 MB';
    case 'INVALID_FILE':
      return '无法读取所选文件，请重新选择';
    case 'VALIDATION_ERROR':
      return '输入内容不符合要求，请检查后重试';
    case 'PAGE_LIMIT_EXCEEDED':
      return '数据超出可读取的页数上限，无法完整加载';
    case 'NETWORK':
      return '暂时无法连接服务器，请检查网络后重试';
    case 'SERVICE_UNAVAILABLE':
      return '服务暂时不可用，请稍后重试';
    default:
      return error.retryAfter ? `请求过于频繁，请在 ${error.retryAfter} 秒后重试` : fallback;
  }
}
