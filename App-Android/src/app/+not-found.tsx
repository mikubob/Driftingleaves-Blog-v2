import { Redirect } from 'expo-router';

import { DASHBOARD_HREF } from '@/constants/routes';

export default function NotFoundScreen() {
  return <Redirect href={DASHBOARD_HREF} />;
}
