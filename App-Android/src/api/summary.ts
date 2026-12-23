/**
 * 工作台摘要接口
 * 通过原生层刷新待审统计，管理桌面小组件和分队列提醒。
 */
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

/**
 * 刷新失败只允许保留同一代次的快照，防止上个账号的数据被重新标记。
 */
export function failedSummary(generation: string, saved?: SummaryState): SummaryState {
  if (saved?.generation !== generation) {
    return { generation, status: 'failed' };
  }
  return { ...saved, status: 'failed' };
}

/** 读取本地摘要状态；传入 refresh=true 时触发原生端拉取最新摘要。 */
export async function readSummary(generation: string, refresh = false): Promise<SummaryState> {
  const native = nativeSession();
  return JSON.parse(await (refresh ? native.refreshSummary(generation) : native.summaryState(generation)));
}

/** 切换桌面小组件是否展示待审及浏览量数字。 */
export function setWidgetNumbers(generation: string, show: boolean) {
  return nativeSession().setWidgetNumbers(generation, show);
}

/** 查询桌面小组件的注册状态、固定能力及当前实例数量。 */
export function readWidgetPlacement() {
  return nativeSession().widgetPlacement();
}

/** 向系统桌面发起固定审核小组件的请求。 */
export function requestWidgetPin() {
  return nativeSession().requestWidgetPin();
}

/** 开启或关闭指定审核队列的后台提醒，返回最新摘要状态。 */
export async function setReviewReminder(generation: string, queue: ReviewQueue, enabled: boolean): Promise<SummaryState> {
  return JSON.parse(await nativeSession().setReviewReminder(generation, queue, enabled));
}

/** 读取并消费由桌面小组件冷启动携带的跳转目标。 */
export function takeColdWidgetTarget() {
  return nativeSession().takeColdWidgetTarget();
}
