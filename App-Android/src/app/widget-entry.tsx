import { Redirect, useLocalSearchParams } from 'expo-router';

import { DASHBOARD_HREF } from '@/constants/routes';
import { canBrowseReview, useSession } from '@/session/session';

/**
 * 小组件跳转入口
 * 会话恢复后核对账号代次与审核权限，已登录但目标无效时返回工作台。
 */
export default function WidgetEntryScreen() {
  const { target, generation } = useLocalSearchParams<{ target?: string; generation?: string }>();
  const { state } = useSession();

  if (state.phase === 'loading') return null;
  if (state.phase !== 'ready') return <Redirect href="/login" />;

  if (generation === state.account.generation &&
    (target === 'comments' || target === 'messages') &&
    canBrowseReview(state.account, target)) {
    return <Redirect href={{ pathname: '/review', params: { queue: target } }} />;
  }
  return <Redirect href={DASHBOARD_HREF} />;
}
