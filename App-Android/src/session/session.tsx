import { createContext, use, useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { AppState } from 'react-native';

import { login, logout, readIdentity, readResource, type Capabilities, type LoginCredentials, type Menu, type User } from '@/api/auth';
import { failedSummary, readSummary, setReviewReminder, setWidgetNumbers, type SummaryState } from '@/api/summary';
import type { ReviewQueue } from '@/constants/review-queues';
import { apiBaseUrl, SessionError, sessionErrorText } from '@/lib/api-client';
import {
  canAccessComponent,
  isComponentVisible,
  resolveAccessiblePage,
  visibleMenuGroups,
  type ManagementGroup,
  type PageComponentKey,
  type ResolvedPage,
} from '@/session/navigation';

export type Account = {
  generation: string;
  user: User;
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
  replyDrafts?: Map<string, ReviewReplyDraft>;
  changeWidgetNumbers: (show: boolean) => Promise<void>;
  changeReviewReminder: (queue: ReviewQueue, enabled: boolean) => Promise<void>;
  restore: () => Promise<void>;
  revalidateAccount: (notice?: string) => Promise<void>;
  signIn: (credentials: LoginCredentials, captchaId: string, code: string) => Promise<void>;
  signOut: () => Promise<void>;
};

export type ReviewReplyDraft = { text: string; previousReplyIds?: ReadonlySet<string | undefined> };

const emptyReviewChanges = { comments: 0, messages: 0 };
const Session = createContext<SessionContext | null>(null);

/**
 * 恢复或复核账号
 * 每次核验都分配新的序号，只有最后发起的操作可以更新页面状态。
 */
export async function restoreAccount(
  operation: { current: number },
  setState: (state: SessionState) => void,
  keepReady = false,
  notice?: string,
) {
  const attempt = ++operation.current;
  if (!keepReady) {
    setState({ phase: 'loading' });
  }
  if (!apiBaseUrl) {
    setState({ phase: 'retry', message: '尚未配置管理站点' });
    return;
  }

  let stage = '读取本机登录状态';
  let generation: string | undefined;
  try {
    // 1. 先读取本机账号，未登录时直接显示登录页。
    const identity = await readIdentity();
    if (attempt !== operation.current) return;
    generation = identity.generation;
    if (!identity.userId) {
      setState({ phase: 'login', generation, notice });
      return;
    }

    if (!keepReady) {
      setState({ phase: 'loading', generation });
    }
    // 2. 确认服务端返回的用户与本机一致，再加载该账号的授权信息。
    stage = '核对本人资料';
    const { data: user } = await readResource(generation, 'me');
    if (attempt !== operation.current) return;
    if (user.userId !== identity.userId) {
      throw new SessionError('IDENTITY_MISMATCH');
    }

    // 3. 另一项请求可能正在清理失效凭据，等两项都结束后再回读本机账号。
    const [capabilities, menus] = await Promise.allSettled([
      readResource(generation, 'capabilities'),
      readResource(generation, 'menus'),
    ]);
    if (attempt !== operation.current) return;
    if (capabilities.status === 'rejected') {
      stage = '加载权限';
      throw capabilities.reason;
    }
    if (menus.status === 'rejected') {
      stage = '加载菜单';
      throw menus.reason;
    }

    // 4. 即使重新登录的是同一用户，也不能混用两次登录的权限和菜单。
    stage = '核对本机登录状态';
    const current = await readIdentity();
    if (attempt !== operation.current) return;
    if (current.generation === generation && current.userId === identity.userId) {
      setState({
        phase: 'ready',
        account: { generation, user, capabilities: capabilities.value.data, menus: menus.value.data },
      });
    } else if (!current.userId) {
      setState({ phase: 'login', generation: current.generation, notice: notice ?? '会话已失效，请重新登录' });
    } else {
      setState({ phase: 'retry', message: '登录账号已变化，请重试', generation: current.generation });
    }
  } catch (error) {
    if (attempt !== operation.current) return;
    const current = await readIdentity().catch(() => null);
    if (attempt !== operation.current) return;
    if (current && !current.userId) {
      setState({ phase: 'login', generation: current.generation, notice: notice ?? '会话已失效，请重新登录' });
      return;
    }
    const message = current && generation && current.generation !== generation
      ? '登录账号已变化，请重试'
      : `${stage}失败，${sessionErrorText(error, '请稍后重试')}`;
    setState({ phase: 'retry', message, generation: current?.generation });
  }
}

/**
 * 移动端会话管理
 * 维护当前账号、权限和菜单，按会话代次隔离审核草稿和摘要刷新。
 */
export function SessionProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<SessionState>({ phase: 'loading' });
  const operation = useRef(0);
  const [summary, setSummary] = useState<SummaryState>();
  const [refreshingGeneration, setRefreshingGeneration] = useState<string>();
  const summaryRequest = useRef<string>(undefined);
  const generation = state.phase === 'ready' ? state.account.generation : undefined;
  const [reviewChanges, setReviewChanges] = useState(emptyReviewChanges);
  // 仅在有权访问留言时持有草稿，换号或失去权限后丢弃旧 Map。
  const draftGeneration = state.phase === 'ready' && canBrowseReview(state.account, 'messages')
    ? state.account.generation
    : undefined;
  const replyDrafts = useMemo(
    () => draftGeneration ? new Map<string, ReviewReplyDraft>() : undefined,
    [draftGeneration],
  );

  const verifyAccount = useCallback(async (keepReady: boolean, notice?: string) => {
    if (!keepReady) {
      setSummary(undefined);
      setReviewChanges(emptyReviewChanges);
    }
    await restoreAccount(operation, setState, keepReady, notice);
  }, []);

  const restore = useCallback(() => verifyAccount(false), [verifyAccount]);
  const revalidateAccount = useCallback((notice?: string) => verifyAccount(true, notice), [verifyAccount]);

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
      if (saved.status === 'signedOut') {
        await restore();
        return;
      }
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
        setSummary((saved) => failedSummary(generation, saved));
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
    setSummary(undefined);
    setReviewChanges(emptyReviewChanges);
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
      signOut,
    }}>
      {children}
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
