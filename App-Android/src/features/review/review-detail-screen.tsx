import { Redirect, router, useLocalSearchParams } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useEffect, useEffectEvent, useRef, useState, type ComponentRef } from 'react';
import {
  KeyboardAvoidingView,
  Pressable,
  ScrollView,
  StyleSheet,
  TextInput,
  useColorScheme,
  View,
} from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { batchDeleteDiscussion, readReviewDetail, replyToMessage, reviewNodeId, submitReview } from '@/api/review';
import { AdminBadge, type BadgeTone } from '@/components/admin-badge';
import { BottomSheet } from '@/components/bottom-sheet';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { SkeletonBox } from '@/components/skeleton';
import { ThemedText } from '@/components/themed-text';
import { ToastPill, type ToastTone } from '@/components/toast-pill';
import { reviewQueues, type ReviewQueue } from '@/constants/review-queues';
import { DASHBOARD_HREF } from '@/constants/routes';
import { cardShadow, Fonts, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { isSessionEnded, SessionError, sessionErrorText } from '@/lib/api-client';
import { canBrowseReview, useSession, type ReviewReplyDraft } from '@/session/session';

/** 审核详情外层入口：校验路由参数、十进制 ID 与访问权限，会话或记录切换时重置对话视图。 */
export default function ReviewDetailScreen() {
  const { queue, id } = useLocalSearchParams<{ queue?: string; id?: string }>();
  const current = reviewQueues.find((item) => item.queue === queue);
  const { state } = useSession();
  if (state.phase !== 'ready') return null;
  const { account } = state;
  if (!current || typeof id !== 'string' || !/^[1-9]\d{0,18}$/.test(id) || !canBrowseReview(account, current.queue)) {
    return <Redirect href={DASHBOARD_HREF} />;
  }

  const scope = account.capabilities.dataScopes[current.queue === 'comments' ? 'blog:comment:review' : 'blog:message:review'];
  const canReview = current.queue === 'comments' ? !!scope : scope === 'ALL';
  const moderateScope = account.capabilities.dataScopes[current.queue === 'comments' ? 'blog:comment:moderate' : 'blog:message:moderate'];
  const canModerate = current.queue === 'comments' ? !!moderateScope : moderateScope === 'ALL';
  return (
    <Conversation
      key={`${account.generation}:${queue}:${id}`}
      queue={current.queue}
      id={id}
      generation={account.generation}
      userId={account.user.userId}
      canReview={canReview}
      canModerate={canModerate}
    />
  );
}

type Detail = Awaited<ReturnType<typeof readReviewDetail>>;
const statusLabels: Record<number, string> = { 0: '待审', 1: '已通过', 2: '已驳回' };
const statusTones: Record<number, BadgeTone> = { 0: 'pending', 1: 'success', 2: 'danger' };

/** 评论/留言对话详情主体：展示完整讨论树，支持单条通过/驳回、删除分支及回复已通过的留言。 */
function Conversation({
  queue,
  id,
  generation,
  userId,
  canReview,
  canModerate,
}: {
  queue: ReviewQueue;
  id: string;
  generation: string;
  userId: string;
  canReview: boolean;
  canModerate: boolean;
}) {
  const colors = useTheme();
  const isDark = useColorScheme() === 'dark';
  const { restore, reviewChanged, replyDrafts } = useSession();
  const [detail, setDetail] = useState<Detail>();
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState<{ text: string; tone: ToastTone }>();
  const [error, setError] = useState<string>();
  const [confirmReject, setConfirmReject] = useState(false);
  const [confirmDeleteBranch, setConfirmDeleteBranch] = useState(false);
  const [replyFocused, setReplyFocused] = useState(false);
  const [draft, setDraft] = useState<ReviewReplyDraft>(() =>
    queue === 'messages' ? replyDrafts.get(id) ?? { text: '' } : { text: '' },
  );
  const requestInFlight = useRef(false);
  const scroll = useRef<ComponentRef<typeof ScrollView>>(null);
  const positioned = useRef(false);

  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(() => setNotice(undefined), 4200);
    return () => clearTimeout(timer);
  }, [notice]);

  /** 重新拉取当前对话树详情与最新版本号。 */
  async function reload() {
    setError(undefined);
    try {
      setDetail(await readReviewDetail(generation, queue, id));
    } catch (failure) {
      setDetail(undefined);
      if (isSessionEnded(failure)) {
        await restore();
        return;
      }
      setError(reviewError(failure, '对话加载失败'));
    }
  }

  /** 串行执行详情页异步操作，防止审核、删除与回复并发冲突。 */
  async function run(action: () => Promise<void>) {
    if (requestInFlight.current) return;
    requestInFlight.current = true;
    setBusy(true);
    try {
      await action();
    } finally {
      requestInFlight.current = false;
      setBusy(false);
    }
  }

  const loadInitial = useEffectEvent(() => void run(reload));
  useEffect(() => {
    const timer = setTimeout(() => loadInitial(), 0);
    return () => clearTimeout(timer);
  }, []);

  /** 带版本号提交单条通过或驳回结果，完成后通知队列变更并回读最新详情。 */
  async function review(status: 1 | 2) {
    if (!detail || !canReview) return;
    setConfirmReject(false);
    await run(async () => {
      setNotice(undefined);
      try {
        await submitReview(generation, queue, id, detail.revision, status);
        setNotice({ text: status === 1 ? '审核已通过' : '审核已驳回', tone: status === 1 ? 'success' : 'warning' });
      } catch (failure) {
        if (isSessionEnded(failure)) {
          await restore();
          return;
        }
        setNotice({ text: reviewError(failure, '审核结果待核对，请查看最新状态'), tone: 'error' });
      }
      reviewChanged(queue);
      await reload();
    });
  }

  /** 删除当前评论或留言分支及其下全部子回复，成功后返回队列页。 */
  async function deleteBranch() {
    if (!detail || !canModerate) return;
    setConfirmDeleteBranch(false);
    await run(async () => {
      setNotice(undefined);
      try {
        await batchDeleteDiscussion(generation, queue, [id]);
        reviewChanged(queue);
        goBack();
      } catch (failure) {
        if (isSessionEnded(failure)) {
          await restore();
          return;
        }
        setNotice({ text: reviewError(failure, '删除分支失败，请刷新后重试'), tone: 'error' });
        await reload();
      }
    });
  }

  /** 同步更新留言回复草稿与会话级草稿缓存。 */
  function saveDraft(value: ReviewReplyDraft) {
    if (value.text) {
      replyDrafts.set(id, value);
    } else {
      replyDrafts.delete(id);
    }
    setDraft(value);
  }

  /** 发送留言回复，提交前记录已有回复 ID 以便结果不明时回读核对。 */
  async function sendReply() {
    const text = draft.text.trim();
    if (!detail || !text || Array.from(text).length > 2000 || draft.previousReplyIds) return;
    await run(async () => {
      setNotice(undefined);
      // 1. 记下提交前的回复 ID；结果不明时可用它识别本次回复。
      const previousReplyIds = new Set(detail.nodes.map(reviewNodeId));
      saveDraft({ text: draft.text, previousReplyIds });
      try {
        // 2. 收到成功响应则清除草稿；明确拒绝时保留正文以便重试。
        await replyToMessage(generation, id, text);
        saveDraft({ text: '' });
        setNotice({ text: '回复已发送', tone: 'success' });
      } catch (failure) {
        if (isSessionEnded(failure)) {
          await restore();
          return;
        }
        if (failure instanceof SessionError && failure.status && failure.status < 500 && failure.status !== 201) {
          saveDraft({ text: draft.text });
          setNotice({ text: reviewError(failure, '发送失败，请检查回复后重试'), tone: 'error' });
        }
      }
      // 3. 回读对话，确认结果不明的回复是否已经存在。
      await reload();
    });
  }

  const nodes = detail?.nodes ?? [];
  const hasChildren = nodes.some((node) => node.parentId === id);
  const foundReply =
    !!draft.previousReplyIds &&
    nodes.some(
      (node) =>
        node.parentId === id &&
        node.author?.userId === userId &&
        node.content === draft.text.trim() &&
        !draft.previousReplyIds?.has(reviewNodeId(node)),
    );
  const depths = new Map<string | undefined, number>();
  const replyLength = Array.from(draft.text.trim()).length;

  /** 返回上一页，无法回退时回到对应审核队列。 */
  function goBack() {
    if (router.canGoBack()) {
      router.back();
      return;
    }
    router.replace({ pathname: '/review', params: { queue } });
  }

  return (
    <SafeAreaView edges={['top', 'left', 'right']} style={[styles.screen, { backgroundColor: colors.background }]}>
      <View style={[styles.header, { borderBottomColor: colors.hairline, backgroundColor: colors.glass }]}>
        <Pressable accessibilityRole="button" accessibilityLabel="返回" onPress={goBack} style={styles.back}>
          <SymbolView
            name={{ ios: 'chevron.left', android: 'chevron_left' }}
            size={18}
            tintColor={colors.text}
            accessible={false}
          />
          <ThemedText type="smallBold">返回</ThemedText>
        </Pressable>
        <ThemedText accessibilityRole="header" type="heading" style={styles.title} numberOfLines={1}>
          {queue === 'comments' ? '评论对话' : '留言详情'}
        </ThemedText>
        <View style={styles.headerSpacer} />
      </View>

      <KeyboardAvoidingView style={styles.screen} behavior="padding">
        <ScrollView
          ref={scroll}
          contentContainerStyle={styles.content}
          keyboardShouldPersistTaps="handled">
          {busy && !detail && (
            <View style={styles.skeletonStack} accessibilityLabel="正在加载">
              {[0, 1].map((index) => (
                <View
                  key={index}
                  style={[
                    styles.card,
                    { backgroundColor: colors.surface, borderColor: colors.hairline },
                    cardShadow(isDark),
                  ]}>
                  <View style={styles.nodeHead}>
                    <SkeletonBox width={30} height={30} radius={15} />
                    <SkeletonBox width={140} height={14} radius={6} />
                  </View>
                  <SkeletonBox width="100%" height={14} radius={6} />
                  <SkeletonBox width="68%" height={14} radius={6} />
                </View>
              ))}
            </View>
          )}

          {error && (
            <View
              style={[
                styles.errorCard,
                { backgroundColor: colors.dangerSoft, borderColor: colors.dangerBorder },
                cardShadow(isDark),
              ]}>
              <ThemedText accessibilityRole="alert" themeColor="danger">
                {error}
              </ThemedText>
              <ActionButton label="重试" variant="secondary" onPress={() => void run(reload)} />
            </View>
          )}

          {nodes.map((node) => {
            const nodeId = reviewNodeId(node);
            const depth = node.parentId ? (depths.get(node.parentId) ?? 0) + 1 : 0;
            depths.set(nodeId, depth);
            const selected = nodeId === id;
            const nickname = node.author?.nickname || '站点用户';
            const statusText = statusLabels[node.status] ?? '待审';
            const statusTone = statusTones[node.status] ?? 'neutral';

            return (
              <View
                key={nodeId}
                style={
                  depth
                    ? [
                        styles.branch,
                        { marginLeft: Math.min(depth, 4) * 14, borderLeftColor: colors.border },
                      ]
                    : undefined
                }
                onLayout={
                  selected
                    ? (event) => {
                        const { y } = event.nativeEvent.layout;
                        if (positioned.current) return;
                        positioned.current = true;
                        if (depth > 1) {
                          scroll.current?.scrollTo({ y: Math.max(0, y - 72), animated: false });
                        }
                      }
                    : undefined
                }>
                <PressableScale
                  accessibilityRole={selected ? undefined : 'button'}
                  disabled={selected || busy}
                  dimWhenDisabled={!selected}
                  pressedScale={0.98}
                  reboundScale={1.01}
                  onPress={() => {
                    // 在当前对话页切换审核目标，返回时直接回到入口页。
                    if (nodeId) {
                      router.setParams({ id: nodeId });
                    }
                  }}
                  style={[
                    styles.card,
                    {
                      backgroundColor: selected ? colors.selectionSurface : colors.surface,
                      borderColor: selected ? colors.selectionBorder : colors.hairline,
                      borderWidth: selected ? 1.5 : 1,
                    },
                    cardShadow(isDark),
                  ]}>
                  <View style={styles.nodeHead}>
                    <View
                      style={[
                        styles.avatar,
                        { backgroundColor: selected ? colors.action : colors.backgroundElement },
                      ]}>
                      <ThemedText
                        style={[
                          styles.avatarText,
                          { color: selected ? colors.actionText : colors.text },
                        ]}>
                        {Array.from(nickname)[0]}
                      </ThemedText>
                    </View>
                    <View style={styles.nodeMeta}>
                      <ThemedText type="smallBold" numberOfLines={1}>
                        {nickname} · {statusText}
                      </ThemedText>
                      {!!node.createTime && (
                        <ThemedText type="caption" themeColor="textMuted" numberOfLines={1}>
                          {new Date(node.createTime).toLocaleString('zh-CN', { hour12: false })}
                        </ThemedText>
                      )}
                    </View>
                    <AdminBadge label={statusText} tone={statusTone} dot />
                  </View>

                  {(selected || node.isSecret === 1) && (
                    <View style={styles.tagRow}>
                      {selected && <AdminBadge label="当前节点" tone="solid" pill />}
                      {node.isSecret === 1 && <AdminBadge label="🔒 私密留言" tone="private" />}
                    </View>
                  )}

                  <ThemedText style={styles.nodeContent}>{node.content}</ThemedText>
                </PressableScale>
              </View>
            );
          })}

          {queue === 'messages' && (draft.previousReplyIds || (canReview && detail?.selected.status === 1)) && (
            <View
              style={[
                styles.replyCard,
                { backgroundColor: colors.surface, borderColor: colors.hairline },
                cardShadow(isDark),
              ]}>
              <View style={styles.replyHead}>
                <ThemedText type="smallBold">回复留言</ThemedText>
                <ThemedText
                  type="caption"
                  themeColor={replyLength > 2000 ? 'danger' : 'textMuted'}
                  style={styles.counter}>
                  {replyLength}/2000
                </ThemedText>
              </View>
              <TextInput
                accessibilityLabel="回复正文"
                placeholder="输入回复内容"
                placeholderTextColor={colors.textMuted}
                value={draft.text}
                multiline
                editable={!busy && !draft.previousReplyIds}
                onFocus={() => setReplyFocused(true)}
                onBlur={() => setReplyFocused(false)}
                onChangeText={(text) => saveDraft({ text })}
                style={[
                  styles.replyInput,
                  {
                    backgroundColor: colors.background,
                    borderColor: replyFocused ? colors.selectionBorder : colors.border,
                    color: colors.text,
                  },
                ]}
              />
              {draft.previousReplyIds ? (
                <View style={styles.uncertainBox}>
                  <ThemedText accessibilityRole="alert" type="small" themeColor="textSecondary">
                    {busy
                      ? '正在发送或核对回复'
                      : foundReply
                        ? '对话里已找到这条回复，请核对内容'
                        : '回复结果尚未确认，请刷新对话核对'}
                  </ThemedText>
                  <ActionButton
                    label={foundReply ? '核对完成' : '刷新对话'}
                    variant="secondary"
                    disabled={busy}
                    onPress={foundReply ? () => saveDraft({ text: '' }) : () => void run(reload)}
                  />
                  {!busy && detail && !foundReply && (
                    <ActionButton
                      label="清除这次输入"
                      variant="ghost"
                      onPress={() => saveDraft({ text: '' })}
                    />
                  )}
                </View>
              ) : (
                <ActionButton
                  label={busy ? '处理中…' : '发送回复'}
                  loading={busy}
                  disabled={busy || !draft.text.trim() || replyLength > 2000}
                  onPress={() => void sendReply()}
                />
              )}
            </View>
          )}
        </ScrollView>

        {(canReview || canModerate) && detail && (
          <SafeAreaView
            edges={['bottom']}
            style={[styles.actionsBar, { backgroundColor: colors.tabBar, borderTopColor: colors.hairline }]}>
            {canModerate && (
              <ActionButton
                label="删除分支"
                variant="danger"
                disabled={busy}
                onPress={() => setConfirmDeleteBranch(true)}
                style={styles.actionButton}
              />
            )}
            {canReview && (
              <>
                <ActionButton
                  label="驳回"
                  variant="secondary"
                  disabled={busy || detail.selected.status === 2}
                  onPress={() => (hasChildren ? setConfirmReject(true) : void review(2))}
                  style={styles.actionButton}
                />
                <ActionButton
                  label="通过"
                  variant="primary"
                  disabled={busy || detail.selected.status === 1}
                  onPress={() => void review(1)}
                  style={styles.actionButton}
                />
              </>
            )}
          </SafeAreaView>
        )}
      </KeyboardAvoidingView>

      {confirmReject && (
        <BottomSheet title={queue === 'comments' ? '驳回父评论' : '驳回父留言'} compact close={() => setConfirmReject(false)}>
          <View
            style={[
              styles.warnBox,
              { backgroundColor: colors.dangerSoft, borderColor: colors.dangerBorder },
            ]}>
            <ThemedText type="small" themeColor="danger">
              驳回后，这条{queue === 'comments' ? '评论' : '留言'}和其下所有回复都会从公开页面隐藏，子回复原有审核状态保留。
            </ThemedText>
          </View>
          <View style={styles.sheetActions}>
            <ActionButton
              label="取消"
              variant="secondary"
              onPress={() => setConfirmReject(false)}
              style={styles.actionButton}
            />
            <ActionButton
              label="确认驳回"
              variant="danger"
              onPress={() => void review(2)}
              style={styles.actionButton}
            />
          </View>
        </BottomSheet>
      )}

      {confirmDeleteBranch && (
        <BottomSheet title="删除分支" compact close={() => setConfirmDeleteBranch(false)}>
          <View
            style={[
              styles.warnBox,
              { backgroundColor: colors.dangerSoft, borderColor: colors.dangerBorder },
            ]}>
            <ThemedText type="small" themeColor="danger">
              删除分支后，当前{queue === 'comments' ? '评论' : '留言'}及其下全部子回复都会被永久删除且不可恢复。
            </ThemedText>
          </View>
          <View style={styles.sheetActions}>
            <ActionButton
              label="取消"
              variant="secondary"
              onPress={() => setConfirmDeleteBranch(false)}
              style={styles.actionButton}
            />
            <ActionButton
              label="确认删除分支"
              variant="danger"
              onPress={() => void deleteBranch()}
              style={styles.actionButton}
            />
          </View>
        </BottomSheet>
      )}

      <ToastPill message={notice?.text} tone={notice?.tone} />
    </SafeAreaView>
  );
}

/** 将审核接口异常映射为贴合业务语境的中文提示。 */
function reviewError(failure: unknown, fallback: string) {
  if (failure instanceof SessionError) {
    if (failure.status === 404) return '这条记录已删除或超出查询范围';
    if (failure.status === 412) return '记录已被更新，请核对刷新后的详情并重新确认';
    if (failure.code === 'STATE_CONFLICT') return '当前对话状态已变化，请查看上级记录和最新状态';
    if (failure.code === 'FORBIDDEN') return '当前账号没有此操作权限，请返回队列';
  }
  return sessionErrorText(failure, fallback);
}

const styles = StyleSheet.create({
  screen: {
    flex: 1,
  },
  header: {
    minHeight: 50,
    flexDirection: 'row',
    alignItems: 'center',
    paddingHorizontal: 10,
    borderBottomWidth: StyleSheet.hairlineWidth,
  },
  back: {
    minWidth: 64,
    minHeight: 48,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 2,
    paddingHorizontal: 6,
  },
  title: {
    flex: 1,
    textAlign: 'center',
  },
  headerSpacer: {
    minWidth: 64,
  },
  content: {
    padding: 16,
    gap: 12,
    paddingBottom: 28,
  },
  skeletonStack: {
    gap: 12,
  },
  errorCard: {
    borderRadius: Radii.card,
    borderWidth: 1,
    padding: 16,
    gap: 12,
  },
  branch: {
    borderLeftWidth: 2,
    paddingLeft: 12,
  },
  card: {
    borderRadius: Radii.card,
    padding: 15,
    gap: 10,
  },
  nodeHead: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
  },
  avatar: {
    width: 30,
    height: 30,
    borderRadius: 15,
    alignItems: 'center',
    justifyContent: 'center',
  },
  avatarText: {
    fontSize: 13,
    fontWeight: '700',
  },
  nodeMeta: {
    flex: 1,
    minWidth: 0,
    gap: 1,
  },
  tagRow: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    gap: 6,
  },
  nodeContent: {
    fontSize: 15,
    lineHeight: 23,
  },
  replyCard: {
    borderRadius: Radii.card,
    borderWidth: 1,
    padding: 15,
    gap: 12,
    marginTop: 4,
  },
  replyHead: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
  },
  counter: {
    fontFamily: Fonts.mono,
    fontVariant: ['tabular-nums'],
  },
  replyInput: {
    minHeight: 88,
    borderRadius: Radii.control,
    borderWidth: 1,
    paddingHorizontal: 12,
    paddingVertical: 10,
    fontSize: 14.5,
    lineHeight: 21,
    textAlignVertical: 'top',
  },
  uncertainBox: {
    gap: 10,
  },
  actionsBar: {
    flexDirection: 'row',
    gap: 10,
    paddingHorizontal: 16,
    paddingTop: 12,
    paddingBottom: 14,
    borderTopWidth: StyleSheet.hairlineWidth,
  },
  actionButton: {
    flex: 1,
  },
  warnBox: {
    borderRadius: Radii.control,
    borderWidth: 1,
    padding: 12,
  },
  sheetActions: {
    flexDirection: 'row',
    gap: 10,
    marginTop: 4,
  },
});
