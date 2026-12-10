import { createContext, use, useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { AppState } from 'react-native';
import * as Linking from 'expo-linking';

import { login, logout, readIdentity, readResource, type Capabilities, type LoginCredentials, type Menu, type User } from '@/api/auth';
import { finishBrowserAuthorization, isBrowserCallback } from '@/session/browser-authorization';
import { readSummary, setReviewReminder, setWidgetNumbers, type SummaryState } from '@/api/summary';
import { BottomSheet } from '@/components/bottom-sheet';
import { ActionButton } from '@/components/pressable-scale';
import { ThemedText } from '@/components/themed-text';
import type { ReviewQueue } from '@/constants/review-queues';
import { apiBaseUrl, SessionError, sessionErrorText } from '@/lib/api-client';
import {
  allowedPages,
  canAccessComponent,
  isComponentVisible,
  resolveAccessiblePage,
  visibleMenuGroups,
  visibleMenuPages,
  type ManagementGroup,
  type PageComponentKey,
  type ResolvedPage,
} from '@/session/navigation';

export type Account = {
  generation: string;
  user: User;
  revision: string;
  capabilities: Capabilities;
  menus: Menu[];
};

type SessionState =
  | { phase: 'loading'; generation?: string }
  | { phase: 'retry'; message: string; generation?: string }
  | { phase: 'login'; generation: string; notice?: string }
  | { phase: 'ready'; account: Account };

type SessionContext = {
  state: SessionState;
  summary?: SummaryState;
  refreshing: boolean;
  refreshSummary: () => Promise<void>;
  reviewChanges: Record<ReviewQueue, number>;
  reviewChanged: (queue: ReviewQueue) => void;
  replyDrafts: Map<string, ReviewReplyDraft>;
  changeWidgetNumbers: (show: boolean) => Promise<void>;
  changeReviewReminder: (queue: ReviewQueue, enabled: boolean) => Promise<void>;
  restore: () => Promise<void>;
  revalidateAccount: (notice?: string) => Promise<void>;
  signIn: (credentials: LoginCredentials, captchaId: string, code: string) => Promise<void>;
  browserBindingVersion: number;
  signOut: () => Promise<void>;
};

export type ReviewReplyDraft = { text: string; previousReplyIds?: ReadonlySet<string | undefined> };

const emptyReviewChanges = { comments: 0, messages: 0 };
const signedOutReplyDrafts = new Map<string, ReviewReplyDraft>();
const Session = createContext<SessionContext | null>(null);

/** 管理手机端登录会话、权限菜单、浏览器绑定回调与摘要轮询状态的根 Provider。 */
export function SessionProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<SessionState>({ phase: 'loading' });
  const [browserBindingVersion, setBrowserBindingVersion] = useState(0);
  const [browserNotice, setBrowserNotice] = useState<{ title: string; message?: string }>();
  const linkingUrl = Linking.useLinkingURL();
  const operation = useRef(0);
  const [summary, setSummary] = useState<SummaryState>();
  const [refreshingGeneration, setRefreshingGeneration] = useState<string>();
  const summaryRequest = useRef<string>(undefined);
  const generation = state.phase === 'ready' ? state.account.generation : undefined;
  const [reviewChanges, setReviewChanges] = useState(emptyReviewChanges);
  const replyDrafts = useMemo(
    () => generation ? new Map<string, ReviewReplyDraft>() : signedOutReplyDrafts,
    [generation]
  );

  const verifyAccount = useCallback(async (keepReady: boolean, notice?: string) => {
    const attempt = ++operation.current;
    if (!keepReady) setState({ phase: 'loading' });
    if (!apiBaseUrl) {
      setState({ phase: 'retry', message: '尚未配置管理站点' });
      return;
    }

    try {
      // 1. 读取 Android 保存的账号代次。没有凭据时进入登录页。
      const identity = await readIdentity();
      if (attempt !== operation.current) return;
      if (!identity.userId) {
        setState({ phase: 'login', generation: identity.generation, notice });
        return;
      }

      // 2. 向服务端核对本人资料，再并行读取权限和菜单。
      const { generation, userId } = identity;
      if (!keepReady) setState({ phase: 'loading', generation });
      const { data: user, revision } = await readResource(generation, 'me');
      if (attempt !== operation.current) return;
      if (user.userId !== userId || !revision) {
        throw new Error('本人资料不完整');
      }

      const [{ data: capabilities }, { data: menus }] = await Promise.all([
        readResource(generation, 'capabilities'),
        readResource(generation, 'menus'),
      ]);
      // 3. 回读本机会话，避免把切换账号前取得的权限用于当前账号。
      const current = await readIdentity();
      if (attempt !== operation.current) return;
      if (current.generation === generation && current.userId === userId) {
        setState({ phase: 'ready', account: { generation, user, revision, capabilities, menus } });
      } else if (!current.userId) {
        setState({ phase: 'login', generation: current.generation, notice: notice ?? '会话已失效，请重新登录' });
      } else {
        setState({ phase: 'retry', message: '登录账号已变化，请重试', generation: current.generation });
      }
    } catch (error) {
      if (attempt !== operation.current) return;
      // 两项并行读取中任一项的 401 都可能已清理凭据，重新读取原生状态。
      const current = await readIdentity().catch(() => null);
      if (attempt !== operation.current) return;
      if (current && !current.userId) {
        setState({ phase: 'login', generation: current.generation, notice: notice ?? '会话已失效，请重新登录' });
      } else {
        setState({
          phase: 'retry',
          message: sessionErrorText(error, '暂时无法恢复会话，请重试'),
          generation: current?.generation,
        });
      }
    }
  }, []);

  const restore = useCallback(() => verifyAccount(false), [verifyAccount]);
  const revalidateAccount = useCallback((notice?: string) => verifyAccount(true, notice), [verifyAccount]);

  const browserCallback = useCallback(async (url: string) => {
    if (!isBrowserCallback(url)) return;
    try {
      const result = await finishBrowserAuthorization(url);
      if (result?.result === 'bound') {
        setBrowserBindingVersion((version) => version + 1);
        setBrowserNotice({ title: '第三方账号已绑定' });
      }
    } catch (error) {
      const fallback = '授权未完成，请重新发起';
      const message = error instanceof SessionError && error.code === 'AUTH_FAILED'
        ? fallback
        : sessionErrorText(error, fallback);
      setBrowserNotice({ title: '第三方授权', message });
    }
  }, []);

  useEffect(() => {
    if (linkingUrl && isBrowserCallback(linkingUrl)) {
      Linking.clearInitialURL();
      // 延后到微任务执行，避免在 effect 同步阶段直接触发回调内的状态更新。
      queueMicrotask(() => {
        void browserCallback(linkingUrl);
      });
    }
  }, [browserCallback, linkingUrl]);

  useEffect(() => {
    const timer = setTimeout(() => void restore(), 0);
    return () => clearTimeout(timer);
  }, [restore]);

  const refreshSummary = useCallback(async () => {
    if (!generation || summaryRequest.current === generation) return;
    const attempt = operation.current;
    summaryRequest.current = generation;
    setRefreshingGeneration(generation);
    try {
      const saved = await readSummary(generation);
      if (attempt !== operation.current) return;
      setSummary(saved);
      const latest = await readSummary(generation, true);
      if (attempt !== operation.current) return;
      if (latest.status === 'signedOut') {
        await restore();
      } else {
        setSummary(latest);
      }
    } catch {
      if (attempt === operation.current) {
        setSummary((saved) => ({ ...saved, generation, status: 'failed' }));
      }
    } finally {
      if (summaryRequest.current === generation) {
        summaryRequest.current = undefined;
        setRefreshingGeneration(undefined);
      }
    }
  }, [generation, restore]);

  useEffect(() => {
    if (!generation) return;
    const timer = setTimeout(() => void refreshSummary(), 0);
    const listener = AppState.addEventListener('change', (status) => {
      if (status === 'active') {
        void revalidateAccount().then(() => refreshSummary());
      }
    });
    return () => {
      clearTimeout(timer);
      listener.remove();
    };
  }, [generation, refreshSummary, revalidateAccount]);

  async function changeWidgetNumbers(show: boolean) {
    if (!generation) return;
    await setWidgetNumbers(generation, show);
    setSummary((current) => current?.generation === generation ? { ...current, showNumbers: show } : current);
  }

  async function changeReviewReminder(queue: ReviewQueue, enabled: boolean) {
    if (!generation) return;
    const saved = await setReviewReminder(generation, queue, enabled);
    setSummary((current) => current?.generation === generation ? { ...current, reminders: saved.reminders } : current);
  }

  async function signIn(credentials: LoginCredentials, captchaId: string, code: string) {
    if (state.phase !== 'login') return;
    const attempt = ++operation.current;
    await login(state.generation, credentials, captchaId, code);
    if (attempt === operation.current) {
      await restore();
    }
  }

  async function signOut() {
    const generation = state.phase === 'ready' ? state.account.generation : state.generation;
    if (!generation || state.phase === 'login') return;
    const attempt = ++operation.current;
    setState({ phase: 'loading' });
    let notice: string | undefined;
    try {
      await logout(generation);
    } catch {
      notice = '本机已退出，未能确认服务器撤销此会话';
    }
    const current = await readIdentity().catch(() => null);
    if (attempt !== operation.current) return;
    if (current && !current.userId) {
      setState({ phase: 'login', generation: current.generation, notice });
    } else {
      setState({ phase: 'retry', message: '无法确认本机退出状态，请重试', generation: current?.generation });
    }
  }

  return (
    <Session.Provider value={{
      state,
      summary: summary?.generation === generation ? summary : undefined,
      refreshing: generation !== undefined && refreshingGeneration === generation,
      refreshSummary,
      reviewChanges,
      reviewChanged: (queue) => {
        setReviewChanges((changes) => ({ ...changes, [queue]: changes[queue] + 1 }));
        void refreshSummary();
      },
      replyDrafts,
      changeWidgetNumbers,
      changeReviewReminder,
      restore,
      revalidateAccount,
      signIn,
      browserBindingVersion,
      signOut,
    }}>
      {children}
      {browserNotice && (
        <BottomSheet compact title={browserNotice.title} close={() => setBrowserNotice(undefined)}
          footer={<ActionButton label="知道了" onPress={() => setBrowserNotice(undefined)} />}>
          {browserNotice.message && <ThemedText>{browserNotice.message}</ThemedText>}
        </BottomSheet>
      )}
    </Session.Provider>
  );
}

/** 读取当前会话上下文，必须在 SessionProvider 内部调用。 */
export function useSession() {
  const session = use(Session);
  if (!session) throw new Error('会话入口未初始化');
  return session;
}

/** 判断当前账号是否拥有指定业务权限编码。 */
export function hasPermission(account: Account, permission: string): boolean {
  return account.capabilities.permissionCodes.includes(permission);
}

/** 判断当前账号在指定权限上是否为 ALL 数据范围。 */
export function hasAllScope(account: Account, permission: string): boolean {
  return hasPermission(account, permission) && account.capabilities.dataScopes[permission] === 'ALL';
}

/** 返回当前账号可访问的全部页面（含已授权的隐藏页，不含按钮和未登记组件）。 */
export function getAccessiblePages(account: Account): ResolvedPage[] {
  return allowedPages(account.menus, account.capabilities);
}

/** 返回应在菜单导航中展示的可见页面。 */
export function getVisiblePages(account: Account): ResolvedPage[] {
  return visibleMenuPages(account.menus, account.capabilities);
}

/** 返回工作台“全部管理”的可见分组列表，空组自动隐藏。 */
export function getVisibleMenuGroups(account: Account): ManagementGroup[] {
  return visibleMenuGroups(account.menus, account.capabilities);
}

/** 判断页面是否允许访问（区分于菜单可见，已授权隐藏页仍允许站内深链打开）。 */
export function canAccessPage(account: Account, component: PageComponentKey): boolean {
  return canAccessComponent(account.menus, account.capabilities, component);
}

/** 判断页面是否在菜单导航中可见。 */
export function isMenuVisible(account: Account, component: PageComponentKey): boolean {
  return isComponentVisible(account.menus, account.capabilities, component);
}

/** 按组件名或站内路径解析已授权可访问页面，未知组件和按钮节点返回 null。 */
export function resolveAccountPage(
  account: Account,
  query: { component?: string; path?: string },
): ResolvedPage | null {
  return resolveAccessiblePage(account.menus, account.capabilities, query);
}

/** 判断当前账号是否可访问指定审核队列页面。 */
export function canBrowseReview(account: Account, queue: 'comments' | 'messages') {
  return canAccessPage(account, queue === 'comments' ? 'content/comment/index' : 'content/message/index');
}

/** 判断指定审核队列在菜单导航中是否可见。 */
export function isReviewMenuVisible(account: Account, queue: 'comments' | 'messages') {
  return isMenuVisible(account, queue === 'comments' ? 'content/comment/index' : 'content/message/index');
}

/** 判断当前账号是否可访问文章管理页。 */
export function canBrowseArticles(account: Account) {
  return canAccessPage(account, 'content/article/index');
}

/** 判断文章管理在菜单导航中是否可见。 */
export function isArticlesMenuVisible(account: Account) {
  return isMenuVisible(account, 'content/article/index');
}

/** 判断当前账号是否可访问分类管理页。 */
export function canBrowseCategories(account: Account) {
  return canAccessPage(account, 'content/category/index');
}

/** 判断当前账号是否可访问标签管理页。 */
export function canBrowseTags(account: Account) {
  return canAccessPage(account, 'content/tag/index');
}

/** 判断当前账号是否可访问友链管理页。 */
export function canBrowseLinks(account: Account) {
  return canAccessPage(account, 'content/link/index');
}

/** 判断当前账号是否可访问文件管理页。 */
export function canBrowseFiles(account: Account) {
  return canAccessPage(account, 'content/file/index');
}

/** 判断当前账号是否可访问音乐管理页。 */
export function canBrowseMusic(account: Account) {
  return canAccessPage(account, 'content/music/index');
}

/** 判断当前账号是否可访问邮件订阅管理页。 */
export function canBrowseSubscriptions(account: Account) {
  return canAccessPage(account, 'content/rss/index');
}

/** 判断当前账号是否可访问站点配置页。 */
export function canBrowseConfigs(account: Account) {
  return canAccessPage(account, 'system/config/index');
}

/** 判断当前账号是否可访问站长资料页。 */
export function canBrowseOwnerProfile(account: Account) {
  return canAccessPage(account, 'home/profile/index');
}

/** 判断当前账号是否可访问社交链接页。 */
export function canBrowseSocials(account: Account) {
  return canAccessPage(account, 'home/social/index');
}

/** 判断当前账号是否可访问简历经历页。 */
export function canBrowseExperiences(account: Account) {
  return canAccessPage(account, 'cv/experience/index');
}

/** 判断当前账号是否可访问简历技能页。 */
export function canBrowseSkills(account: Account) {
  return canAccessPage(account, 'cv/skill/index');
}

/** 判断当前账号是否可访问统计报表页。 */
export function canBrowseStatistics(account: Account) {
  return canAccessPage(account, 'statistics/overview/index');
}

/** 判断当前账号是否可访问访客管理页。 */
export function canBrowseVisitors(account: Account) {
  return canAccessPage(account, 'statistics/visitor/index');
}

/** 判断当前账号是否可访问浏览记录页。 */
export function canBrowsePageViews(account: Account) {
  return canAccessPage(account, 'statistics/view/index');
}
