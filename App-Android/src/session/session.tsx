import { createContext, use, useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { AppState } from 'react-native';

import { login, logout, readIdentity, readResource, type Capabilities, type Menu, type User } from '@/api/auth';
import { readSummary, setReviewReminder, setWidgetNumbers, type SummaryState } from '@/api/summary';
import type { ReviewQueue } from '@/constants/review-queues';
import { apiBaseUrl, sessionErrorText } from '@/lib/api-client';

type Account = {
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
  signIn: (username: string, password: string, captchaId: string, code: string) => Promise<void>;
  signOut: () => Promise<void>;
};

export type ReviewReplyDraft = { text: string; previousReplyIds?: ReadonlySet<string | undefined> };

const emptyReviewChanges = { comments: 0, messages: 0 };
const signedOutReplyDrafts = new Map<string, ReviewReplyDraft>();
const Session = createContext<SessionContext | null>(null);

export function SessionProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<SessionState>({ phase: 'loading' });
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

  const restore = useCallback(async () => {
    const attempt = ++operation.current;
    setState({ phase: 'loading' });
    if (!apiBaseUrl) {
      setState({ phase: 'retry', message: '尚未配置管理站点' });
      return;
    }

    try {
      // 1. 读取 Android 保存的账号代次。没有凭据时进入登录页。
      const identity = await readIdentity();
      if (attempt !== operation.current) return;
      if (!identity.userId) {
        setState({ phase: 'login', generation: identity.generation });
        return;
      }

      // 2. 向服务端核对本人资料，再并行读取权限和菜单。
      const { generation, userId } = identity;
      setState({ phase: 'loading', generation });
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
        setState({ phase: 'login', generation: current.generation, notice: '会话已失效，请重新登录' });
      } else {
        setState({ phase: 'retry', message: '登录账号已变化，请重试', generation: current.generation });
      }
    } catch (error) {
      if (attempt !== operation.current) return;
      // 两项并行读取中任一项的 401 都可能已清理凭据，重新读取原生状态。
      const current = await readIdentity().catch(() => null);
      if (attempt !== operation.current) return;
      if (current && !current.userId) {
        setState({ phase: 'login', generation: current.generation, notice: '会话已失效，请重新登录' });
      } else {
        setState({
          phase: 'retry',
          message: sessionErrorText(error, '暂时无法恢复会话，请重试'),
          generation: current?.generation,
        });
      }
    }
  }, []);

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
      if (status === 'active') void refreshSummary();
    });
    return () => {
      clearTimeout(timer);
      listener.remove();
    };
  }, [generation, refreshSummary]);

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

  async function signIn(username: string, password: string, captchaId: string, code: string) {
    if (state.phase !== 'login') return;
    const attempt = ++operation.current;
    await login(state.generation, username, password, captchaId, code);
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
      signIn,
      signOut,
    }}>
      {children}
    </Session.Provider>
  );
}

export function useSession() {
  const session = use(Session);
  if (!session) throw new Error('会话入口未初始化');
  return session;
}

export function hasMenu(menus: Menu[], code: string): boolean {
  return menus.some((menu) =>
    (menu.menuCode === code && menu.menuType === 'M' && menu.isVisible === 1) ||
    (menu.children ? hasMenu(menu.children, code) : false));
}

export function canBrowseReview(account: Account, queue: 'comments' | 'messages') {
  const menuCode = queue === 'comments' ? 'comment' : 'message';
  const scope = account.capabilities.dataScopes[`blog:${menuCode}:query`];
  return hasMenu(account.menus, menuCode) && (queue === 'comments' ? !!scope : scope === 'ALL');
}

export function canBrowseArticles(account: Account) {
  return hasMenu(account.menus, 'article') && !!account.capabilities.dataScopes['blog:article:query'];
}
