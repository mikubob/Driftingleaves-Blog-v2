import { Redirect } from 'expo-router';

import { DASHBOARD_HREF } from '@/constants/routes';

/**
 * 未匹配的路由
 * 将未知地址重定向到工作台。
 */
export default function NotFoundScreen() {
  return <Redirect href={DASHBOARD_HREF} />;
}
