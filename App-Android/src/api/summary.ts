import type { ReviewQueue } from '@/constants/review-queues';
import { nativeSession } from '@/lib/api-client';

export type SummaryState = {
  status: 'empty' | 'refreshing' | 'failed' | 'ready' | 'signedOut';
  generation?: string;
  showNumbers?: boolean;
  reminders?: Record<ReviewQueue, boolean> & { notificationsAllowed: boolean };
  statisticsDate?: string;
  asOf?: string;
  lastSuccessAt?: string;
  pendingCommentCount?: string;
  pendingMessageCount?: string;
  pageViewCount?: string;
};

export async function readSummary(generation: string, refresh = false): Promise<SummaryState> {
  const native = nativeSession();
  return JSON.parse(await (refresh ? native.refreshSummary(generation) : native.summaryState(generation)));
}

export function setWidgetNumbers(generation: string, show: boolean) {
  return nativeSession().setWidgetNumbers(generation, show);
}

export async function setReviewReminder(generation: string, queue: ReviewQueue, enabled: boolean): Promise<SummaryState> {
  return JSON.parse(await nativeSession().setReviewReminder(generation, queue, enabled));
}

export function takeColdWidgetTarget() {
  return nativeSession().takeColdWidgetTarget();
}
