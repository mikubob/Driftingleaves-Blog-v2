import { router, useIsFocused, useLocalSearchParams, usePreventRemove } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useLayoutEffect, useRef, useState, type ComponentRef } from 'react';
import {
  BackHandler,
  findNodeHandle,
  Keyboard,
  KeyboardAvoidingView,
  Pressable,
  ScrollView,
  StyleSheet,
  TextInput,
  useColorScheme,
  View,
} from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import {
  pickArticleImage,
  publishArticle,
  readArticle,
  saveArticle,
  uploadArticleImage,
  type ArticleDetail,
  type ArticleFields,
} from '@/api/article';
import { ActionButton, PressableScale } from '@/components/pressable-scale';
import { SkeletonBox } from '@/components/skeleton';
import { ThemedText } from '@/components/themed-text';
import { ToastPill } from '@/components/toast-pill';
import { cardShadow, Fonts, Radii } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';
import { useUploadProgress } from '@/hooks/use-upload-progress';
import { FileUploadProgress } from '@/components/file-upload-progress';
import { apiBaseUrl, isSessionEnded, SessionError, sessionErrorText } from '@/lib/api-client';
import { useSession } from '@/session/session';

import { ArticleConflict } from './article-conflict';
import { ArticlePreview, readBodySelection } from './article-preview';
import { ArticleSettings } from './article-settings';
import { ArticleSheet } from './article-sheet';
import { applyWritingTool, writingTools, type BodyEdit } from './article-writing';

const emptyFields: ArticleFields = {
  title: '',
  slug: '',
  summary: '',
  categoryId: null,
  coverUrl: null,
  articleType: 1,
  originalUrl: null,
  visibility: 1,
  isTop: 0,
  allowComment: 1,
  markdownContent: '',
  tagIds: [],
};

type SavedArticle = { data: ArticleDetail; revision: string };
type ImageSelection = { uri: string; cover: boolean };

/** 从文章详情中提取可编辑的表单字段。 */
function editableFields(article: ArticleDetail): ArticleFields {
  const {
    title,
    slug,
    summary,
    categoryId,
    coverUrl,
    articleType,
    originalUrl,
    visibility,
    isTop,
    allowComment,
    markdownContent,
    tagIds,
  } = article;
  return {
    title,
    slug,
    summary,
    categoryId,
    coverUrl,
    articleType,
    originalUrl,
    visibility,
    isTop,
    allowComment,
    markdownContent,
    tagIds,
  };
}

/** 文章编辑路由壳：会话或文章 ID 变化时通过 key 重建编辑器实例。 */
export default function ArticleEditorRoute() {
  const { id } = useLocalSearchParams<{ id?: string }>();
  const { state } = useSession();
  if (state.phase !== 'ready') return null;
  return <ArticleEditor key={`${state.account.generation}:${id ?? 'new'}`} id={id} />;
}

/** 文章编辑器主体：支持新建草稿、编辑保存、并发冲突合并、插图上传、原生预览与发布。 */
function ArticleEditor({ id }: { id?: string }) {
  const colors = useTheme();
  const isDark = useColorScheme() === 'dark';
  const focused = useIsFocused();
  const { state, restore } = useSession();
  const account = state.phase === 'ready' ? state.account : undefined;
  const generation = account?.generation;
  const permissions = account?.capabilities.permissionCodes;
  const [fields, setFields] = useState(emptyFields);
  const [savedFields, setSavedFields] = useState(emptyFields);
  const [saved, setSaved] = useState<SavedArticle>();
  const [loading, setLoading] = useState(!!id);
  const [loadError, setLoadError] = useState('');
  const [readAttempt, setReadAttempt] = useState(0);
  const [saving, setSaving] = useState(false);
  const inFlight = useRef(false);
  const [createUncertain, setCreateUncertain] = useState(false);
  const [settings, setSettings] = useState(false);
  const [confirmLive, setConfirmLive] = useState(false);
  const [confirmPublish, setConfirmPublish] = useState(false);
  const [retryPublish, setRetryPublish] = useState(false);
  const [refreshRequired, setRefreshRequired] = useState(false);
  const [conflict, setConflict] = useState<SavedArticle>();
  const [showConflict, setShowConflict] = useState(false);
  const [conflictPublish, setConflictPublish] = useState(false);
  const [uploading, setUploading] = useState(false);
  const { progress, trackUpload } = useUploadProgress();
  const [failedImage, setFailedImage] = useState<ImageSelection>();
  const [localImages, setLocalImages] = useState<Record<string, string>>({});
  const [preview, setPreview] = useState(false);
  const bodyInput = useRef<ComponentRef<typeof TextInput>>(null);
  const writingScroll = useRef<ComponentRef<typeof ScrollView>>(null);
  const scrollOffset = useRef(0);
  const beforePreview = useRef({ offset: 0, start: 0, end: 0, bodyFocused: false });
  const selection = useRef({ start: 0, end: 0 });
  const [pendingSelection, setPendingSelection] = useState<{ start: number; end: number }>();
  const [history, setHistory] = useState<{ undo: BodyEdit[]; redo: BodyEdit[] }>({ undo: [], redo: [] });
  const toolRunning = useRef(false);
  const bodyText = useRef('');
  const [leave, setLeave] = useState<(() => void) | null>(null);
  const [allowLeave, setAllowLeave] = useState(false);
  const [notice, setNotice] = useState<{ text: string; error?: boolean }>();
  const existing = saved?.data;
  const online = existing?.status === 1;
  const dirty = Object.keys(fields).some((key) => {
    const field = key as keyof ArticleFields;
    if (field === 'tagIds') return fields.tagIds.join(',') !== savedFields.tagIds.join(',');
    return fields[field] !== savedFields[field];
  });
  const updateScope = account?.capabilities.dataScopes['blog:article:update'];
  const publishScope = account?.capabilities.dataScopes['blog:article:publish'];
  const canUpdateThis = existing
    ? updateScope === 'ALL' || (updateScope === 'SELF' && existing.authorId === account?.user.userId)
    : false;
  const canPublishThis = existing
    ? publishScope === 'ALL' || (publishScope === 'SELF' && existing.authorId === account?.user.userId)
    : publishScope === 'ALL' || publishScope === 'SELF';
  const editable = existing
    ? !existing.deletedAt && canUpdateThis && (!online || canPublishThis)
    : !id && !!permissions?.includes('blog:article:create');
  const canPublish =
    !online &&
    !existing?.deletedAt &&
    canPublishThis &&
    (!!existing || editable);
  const canUpload = editable && !!permissions?.includes('blog:file:upload');
  const canUploadCover = canUpload && (!!existing || updateScope === 'ALL' || updateScope === 'SELF');
  const coverFileId = fields.coverUrl?.match(/^\/api\/v1\/blog\/articles\/\d+\/files\/(\d+)\/content$/)?.[1];
  const resolvedCoverPreview = coverFileId && localImages[coverFileId]
    ? localImages[coverFileId]
    : fields.coverUrl
      ? fields.coverUrl.startsWith('/')
        ? `${apiBaseUrl}${fields.coverUrl}`
        : fields.coverUrl
      : undefined;
  const localOnlyImages = Object.fromEntries(
    Object.entries(localImages).filter(([fileId]) => {
      const target = `/api/v1/blog/articles/${existing?.articleId}/files/${fileId}/content`;
      return savedFields.coverUrl !== target && !savedFields.markdownContent.includes(`](${target})`);
    }),
  );

  const handleSessionError = useCallback(
    (error: unknown) => {
      if (isSessionEnded(error)) void restore();
    },
    [restore],
  );

  useLayoutEffect(() => {
    bodyText.current = fields.markdownContent;
  }, [fields.markdownContent]);

  useEffect(() => {
    if (!id || !generation) return;
    let active = true;
    void readArticle(generation, id).then(
      (result) => {
        if (!active) return;
        const current = editableFields(result.data);
        setSaved(result);
        setFields(current);
        setSavedFields(current);
        setLoading(false);
      },
      (error) => {
        if (!active) return;
        handleSessionError(error);
        setLoadError(sessionErrorText(error, '文章详情加载失败'));
        setLoading(false);
      },
    );
    return () => {
      active = false;
    };
  }, [generation, handleSessionError, id, readAttempt]);

  usePreventRemove((dirty || saving || uploading) && !allowLeave, ({ repeat }) => {
    Keyboard.dismiss();
    if (inFlight.current) {
      setNotice({ text: '操作进行中，请稍候' });
      return;
    }
    setLeave(() => repeat);
  });

  useEffect(() => {
    if (allowLeave) leave?.();
  }, [allowLeave, leave]);

  useEffect(() => {
    if (!notice || notice.error) return;
    const timer = setTimeout(() => setNotice(undefined), 3000);
    return () => clearTimeout(timer);
  }, [notice]);

  useEffect(() => {
    if (!pendingSelection) return;
    const frame = requestAnimationFrame(() => setPendingSelection(undefined));
    return () => cancelAnimationFrame(frame);
  }, [pendingSelection]);

  /** 退出预览模式，并在下一帧恢复编辑前的焦点、光标选区与滚动位置。 */
  const closePreview = useCallback(() => {
    const { offset, start, end, bodyFocused } = beforePreview.current;
    setPreview(false);
    requestAnimationFrame(() => {
      if (bodyFocused) bodyInput.current?.focus();
      bodyInput.current?.setSelection(start, end);
      writingScroll.current?.scrollTo({ y: offset, animated: false });
    });
  }, []);

  useEffect(() => {
    if (!preview || !focused) return;
    const back = BackHandler.addEventListener('hardwareBackPress', () => {
      closePreview();
      return true;
    });
    return () => back.remove();
  }, [closePreview, focused, preview]);

  /** 局部更新文章表单字段，并在非建稿未决状态下清除旧提示。 */
  function update(changes: Partial<ArticleFields>) {
    setFields((current) => ({ ...current, ...changes }));
    if (!createUncertain) setNotice(undefined);
  }

  /** 同步正文输入并清空写作工具的撤销重做栈。 */
  function changeBody(body: string) {
    bodyText.current = body;
    setHistory({ undo: [], redo: [] });
    update({ markdownContent: body });
  }

  /** 执行 Markdown 写作工具或撤销/重做操作，基于原生选区更新正文与光标位置。 */
  async function write(tool: (typeof writingTools)[number][0] | 'undo' | 'redo') {
    const tag = findNodeHandle(bodyInput.current);
    if (tag == null || toolRunning.current) return;
    toolRunning.current = true;
    try {
      // 1. 读取原生输入框正文与选区，输入法组合态或正文未同步时中止。
      const native = await readBodySelection(tag);
      if (!native || native.composing || native.body !== bodyText.current) {
        setNotice({ text: '请完成当前输入后再使用编辑工具', error: true });
        return;
      }
      const range = native.start >= 0 && native.end >= 0 ? native : selection.current;
      const current = {
        body: native.body,
        start: Math.min(range.start, range.end, native.body.length),
        end: Math.min(Math.max(range.start, range.end), native.body.length),
      };

      // 2. 执行撤销/重做或应用写作工具，并维护历史栈。
      let result: BodyEdit;
      if (tool === 'undo' || tool === 'redo') {
        const entries = history[tool];
        const entry = entries.at(-1);
        if (!entry) return;
        const opposite = tool === 'undo' ? 'redo' : 'undo';
        result = entry;
        setHistory({ ...history, [tool]: entries.slice(0, -1), [opposite]: [...history[opposite], current] });
      } else {
        result = applyWritingTool(current, tool);
        setHistory({ undo: [...history.undo.slice(-29), current], redo: [] });
      }

      // 3. 回写正文内容并恢复焦点与目标选区。
      bodyText.current = result.body;
      bodyInput.current?.focus();
      setPendingSelection({ start: result.start, end: result.end });
      update({ markdownContent: result.body });
    } catch {
      setNotice({ text: '暂时无法读取正文选区', error: true });
    } finally {
      toolRunning.current = false;
    }
  }

  /** 切换编辑与预览模式，进入预览前暂存滚动位置、选区与焦点状态。 */
  function togglePreview(mode: boolean) {
    if (mode === preview) return;
    if (!mode) {
      closePreview();
      return;
    }
    beforePreview.current = {
      offset: scrollOffset.current,
      ...selection.current,
      bodyFocused: bodyInput.current?.isFocused() ?? false,
    };
    Keyboard.dismiss();
    setPreview(true);
  }

  /** 选择并上传文章插图或封面，成功后写入表单并记录本地预览映射。 */
  async function selectImage(cover: boolean, retry?: ImageSelection, articleId = existing?.articleId) {
    if (!generation || !articleId || !canUpload || inFlight.current) return;
    inFlight.current = true;
    setUploading(true);
    let selection = retry;
    try {
      // 1. 选择本地图片或沿用失败重试时的图片 URI。
      const uri = retry?.uri ?? (await pickArticleImage(generation));
      if (!uri) return;
      selection = { uri, cover };
      setFailedImage(undefined);
      setNotice(undefined);

      // 2. 上传图片并写入封面地址或追加到正文末尾。
      const fileId = await trackUpload(cover ? '文章封面' : '文章图片', (onProgress) =>
        uploadArticleImage(generation, uri, cover, onProgress),
      );
      const path = `/api/v1/blog/articles/${articleId}/files/${fileId}/content`;
      setLocalImages((current) => ({ ...current, [fileId]: uri }));
      if (!cover) setHistory({ undo: [], redo: [] });
      setFields((current) =>
        cover
          ? { ...current, coverUrl: path }
          : {
              ...current,
              markdownContent: `${current.markdownContent}${current.markdownContent ? '\n\n' : ''}![文章图片](${path})`,
            },
      );
      setNotice({ text: cover ? '封面已上传，文章尚未保存' : '图片已插入，正文尚未保存' });
    } catch (error) {
      // 3. 上传失败时保留可重试信息（图片格式或大小不合法除外）。
      handleSessionError(error);
      const invalid = error instanceof SessionError && error.code === 'INVALID_ARTICLE_IMAGE';
      setFailedImage(invalid ? undefined : selection);
      setNotice({
        text: invalid
          ? '请选择不超过 10 MiB 的 PNG、JPEG 或 WebP 图片'
          : sessionErrorText(error, '图片上传失败'),
        error: true,
      });
    } finally {
      inFlight.current = false;
      setUploading(false);
    }
  }

  /** 读取服务器最新文章版本并打开冲突合并抽屉，保留当前编辑输入。 */
  async function openConflict(articleId: string) {
    if (!generation) return;
    setRefreshRequired(true);
    try {
      setConflict(await readArticle(generation, articleId));
      Keyboard.dismiss();
      setShowConflict(true);
      setNotice({ text: '服务器版本已变化，当前输入已保留', error: true });
    } catch (error) {
      handleSessionError(error);
      setNotice({ text: '最新版本读取失败，当前输入已保留。再次保存可重试读取。', error: true });
    }
  }

  /** 保存草稿或发布文章，内置并发防重、版本冲突处理及发布结果回读核对。 */
  async function save(publish = false, resolution?: { base: SavedArticle; fields: ArticleFields }) {
    // 1. 先处理并发提交和版本冲突。创建结果未确认时先去列表核对，避免重复建稿。
    if (!generation || createUncertain || inFlight.current || (!editable && !(publish && canPublish && !dirty))) {
      return;
    }
    if (!resolution && conflict) {
      Keyboard.dismiss();
      setShowConflict(true);
      return;
    }
    if (!resolution && refreshRequired && saved) {
      inFlight.current = true;
      setSaving(true);
      await openConflict(saved.data.articleId);
      inFlight.current = false;
      setSaving(false);
      return;
    }

    // 2. 固定本次提交的表单内容。请求期间继续输入的内容仍留在编辑器里。
    const submitted = resolution?.fields ?? fields;
    const title = submitted.title.trim();
    const slug = submitted.slug.trim();
    if (!title || !/^[a-zA-Z0-9]+(?:-[a-zA-Z0-9]+)*$/.test(slug)) {
      setNotice({
        text: !title ? '请填写文章标题' : '请填写由字母、数字和连字符组成的 Slug',
        error: true,
      });
      return;
    }
    if (submitted.articleType !== 1 && !submitted.originalUrl?.trim()) {
      setNotice({ text: '请在设置中填写原文链接', error: true });
      return;
    }
    if (publish && !submitted.markdownContent.trim()) {
      setNotice({ text: '发布前请填写正文', error: true });
      return;
    }
    if (new TextEncoder().encode(submitted.markdownContent).length > 1024 * 1024) {
      setNotice({ text: '正文不能超过 1 MiB', error: true });
      return;
    }

    const snapshot = { ...submitted, title, slug };
    let confirmed = resolution?.base ?? saved;
    let publishing = false;
    if (resolution) {
      setHistory({ undo: [], redo: [] });
      setFields(submitted);
      setSaved(resolution.base);
      setSavedFields(editableFields(resolution.base.data));
      setConflict(undefined);
      setShowConflict(false);
      setRefreshRequired(false);
    }
    inFlight.current = true;
    setSaving(true);
    setNotice(undefined);
    try {
      // 3. 上次发布结果不明时，先回读服务端版本，确认是否已经发布。
      if (publish && retryPublish && confirmed) {
        const latest = await readArticle(generation, confirmed.data.articleId);
        if (
          latest.data.status === 1 &&
          JSON.stringify(editableFields(latest.data)) === JSON.stringify(editableFields(confirmed.data))
        ) {
          setSaved(latest);
          setSavedFields(editableFields(latest.data));
          setRetryPublish(false);
          setNotice({ text: '服务器已确认文章发布' });
          return;
        }
        if (latest.revision !== confirmed.revision) {
          setConflict(latest);
          setRefreshRequired(true);
          setShowConflict(true);
          setNotice({ text: '请先核对服务器最新文章状态', error: true });
          return;
        }
      }
      // 4. 新草稿先创建，已有文章带版本完整保存，并更新本地保存基准。
      if (!publish || !confirmed || dirty || (editable && !retryPublish)) {
        const target = confirmed ? { id: confirmed.data.articleId, revision: confirmed.revision } : null;
        confirmed = await saveArticle(generation, snapshot, target);
        const currentSaved = editableFields(confirmed.data);
        setSaved(confirmed);
        setSavedFields(currentSaved);
        // 回填服务端确认的值，保存期间继续修改的字段保留当前输入。
        setFields((current) => {
          const resultFields = { ...current };
          for (const key of Object.keys(currentSaved) as (keyof ArticleFields)[]) {
            if (current[key] === submitted[key]) Object.assign(resultFields, { [key]: currentSaved[key] });
          }
          return resultFields;
        });
      }
      // 5. 用服务端确认的文章 ID 和版本发布；失败后仍可针对同一篇草稿重试。
      if (publish) {
        publishing = true;
        const revision = await publishArticle(generation, confirmed.data.articleId, confirmed.revision);
        setSaved({ revision, data: { ...confirmed.data, status: 1 } });
        setRetryPublish(false);
        try {
          const latest = await readArticle(generation, confirmed.data.articleId);
          if (latest.revision !== revision) {
            setConflict(latest);
            setRefreshRequired(true);
            Keyboard.dismiss();
            setShowConflict(true);
            setNotice({ text: '文章已发布，详情有更新，请核对当前输入', error: true });
            return;
          }
          setSaved(latest);
          setSavedFields(editableFields(latest.data));
        } catch (error) {
          handleSessionError(error);
          setNotice({ text: '文章已发布，最新详情暂时无法读取', error: true });
          return;
        }
      }
      setNotice({
        text: publish ? '文章已发布' : confirmed.data.status === 1 ? '线上文章已更新' : '草稿已保存',
      });
      return confirmed;
    } catch (error) {
      handleSessionError(error);
      if (publishing) setRetryPublish(true);
      if (confirmed && error instanceof SessionError && error.status === 412) {
        setConflictPublish(publish);
        await openConflict(confirmed.data.articleId);
      } else if (publishing) {
        const detail =
          error instanceof SessionError && error.status === 403
            ? '缺少发布权限'
            : sessionErrorText(error, '请核对文章状态后重试');
        setNotice({ text: `草稿已保存，发布未完成。${detail}`, error: true });
      } else if (
        !confirmed &&
        (!(error instanceof SessionError) ||
          ['NETWORK', 'INVALID_RESPONSE', 'SERVICE_UNAVAILABLE'].includes(error.code) ||
          (error.status ?? 0) >= 500)
      ) {
        setCreateUncertain(true);
        setNotice({
          text: '创建结果未确认。请先返回文章列表按标题核对草稿。当前输入仍在此页。',
          error: true,
        });
      } else if ((resolution?.base.data.status === 1 || online) && error instanceof SessionError && error.status === 403) {
        setNotice({ text: '更新线上文章需要发布权限，当前输入已保留', error: true });
      } else {
        setNotice({ text: sessionErrorText(error, '保存失败，请核对标题、Slug 和文章设置'), error: true });
      }
    } finally {
      inFlight.current = false;
      setSaving(false);
    }
  }

  const markdownBytes = (() => {
    let bytes = 0;
    for (const ch of fields.markdownContent) {
      const cp = ch.codePointAt(0) ?? 0;
      bytes += cp <= 0x7f ? 1 : cp <= 0x7ff ? 2 : cp <= 0xffff ? 3 : 4;
    }
    return bytes;
  })();
  const sizeLabel =
    markdownBytes > 0
      ? markdownBytes >= 1024 * 1024
        ? ` · ${(markdownBytes / (1024 * 1024)).toFixed(2)} MB`
        : markdownBytes >= 1024
          ? ` · ${(markdownBytes / 1024).toFixed(1)} KB`
          : ` · ${markdownBytes} B`
      : '';
  const statusText =
    (online
      ? '线上文章'
      : existing?.status === 2
        ? `已下架 #${existing.articleId}`
        : existing
          ? `草稿 #${existing.articleId}`
          : '新建草稿') +
    (dirty ? ' · 未保存' : existing ? ' · 已同步' : '') +
    sizeLabel;

  return (
    <SafeAreaView edges={['top', 'left', 'right']} style={[styles.page, { backgroundColor: colors.background }]}>
      <View style={[styles.header, { borderBottomColor: colors.hairline, backgroundColor: colors.glass }]}>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="返回"
          onPress={() => {
            if (preview) {
              closePreview();
              return;
            }
            if (router.canGoBack()) router.back();
            else router.replace('/articles');
          }}
          style={styles.back}>
          <SymbolView
            name={{ ios: 'chevron.left', android: 'chevron_left' }}
            size={18}
            tintColor={colors.text}
            accessible={false}
          />
          <ThemedText type="smallBold">返回</ThemedText>
        </Pressable>
        <ThemedText accessibilityRole="header" type="heading" style={styles.headerTitle} numberOfLines={1}>
          {existing || id ? '编辑文章' : '新文章'}
        </ThemedText>
        <View style={styles.headerSpacer} />
      </View>

      {loading && (
        <View style={styles.loadingWrap}>
          <SkeletonBox width="45%" height={14} radius={6} />
          <SkeletonBox width="100%" height={46} radius={13} />
          <View
            style={[
              styles.paperSkeleton,
              { backgroundColor: colors.surface, borderColor: colors.hairline },
            ]}>
            <SkeletonBox width="78%" height={26} radius={8} />
            <SkeletonBox width="42%" height={14} radius={6} />
            <SkeletonBox width="100%" height={14} radius={6} />
            <SkeletonBox width="92%" height={14} radius={6} />
            <SkeletonBox width="64%" height={14} radius={6} />
          </View>
        </View>
      )}

      {!!loadError && (
        <View style={styles.errorWrap}>
          <View
            style={[
              styles.errorCard,
              { backgroundColor: colors.surface, borderColor: colors.hairline },
              cardShadow(isDark),
            ]}>
            <ThemedText themeColor="danger">{loadError}</ThemedText>
            <ActionButton
              label="重试"
              variant="secondary"
              onPress={() => {
                setLoadError('');
                setLoading(true);
                setReadAttempt(readAttempt + 1);
              }}
            />
          </View>
        </View>
      )}

      {!loading && !loadError && (
        <KeyboardAvoidingView style={styles.page} behavior="padding">
          <View style={styles.statusStrip}>
            <View style={styles.statusLeft}>
              <View
                style={[
                  styles.statusDot,
                  { backgroundColor: dirty ? colors.comment : existing ? colors.success : colors.textMuted },
                ]}
              />
              <ThemedText type="caption" themeColor="textSecondary">
                {statusText}
              </ThemedText>
            </View>
          </View>

          <View
            style={[
              styles.toolbar,
              { backgroundColor: colors.surface, borderColor: colors.hairline },
              cardShadow(isDark),
            ]}>
            <View style={styles.toolGroup}>
              {([false, true] as const).map((mode) => {
                const active = preview === mode;
                return (
                  <PressableScale
                    key={String(mode)}
                    accessibilityRole="button"
                    accessibilityState={{ selected: active }}
                    pressedScale={0.95}
                    reboundScale={1.02}
                    onPress={() => togglePreview(mode)}
                    style={[
                      styles.toolChip,
                      active && { backgroundColor: colors.infoSoft },
                    ]}>
                    <ThemedText
                      style={[
                        styles.toolChipText,
                        { color: active ? colors.info : colors.textSecondary },
                      ]}>
                      {mode ? '预览' : '编辑'}
                    </ThemedText>
                  </PressableScale>
                );
              })}
            </View>

            <View style={styles.toolGroup}>
              {canUpload && existing && (
                <PressableScale
                  accessibilityRole="button"
                  disabled={saving || uploading}
                  pressedScale={0.95}
                  reboundScale={1.02}
                  onPress={() => {
                    Keyboard.dismiss();
                    void selectImage(false);
                  }}
                  style={[styles.toolChip, { backgroundColor: colors.backgroundElement }]}>
                  <SymbolView
                    name={{ ios: 'photo', android: 'image' }}
                    size={15}
                    tintColor={colors.text}
                    accessible={false}
                  />
                  <ThemedText style={styles.toolChipText}>插图</ThemedText>
                </PressableScale>
              )}
              <PressableScale
                accessibilityRole="button"
                pressedScale={0.95}
                reboundScale={1.02}
                onPress={() => {
                  Keyboard.dismiss();
                  setSettings(true);
                }}
                style={[styles.toolChip, { backgroundColor: colors.backgroundElement }]}>
                <SymbolView
                  name={{ ios: 'slider.horizontal.3', android: 'tune' }}
                  size={15}
                  tintColor={colors.text}
                  accessible={false}
                />
                <ThemedText style={styles.toolChipText}>设置</ThemedText>
              </PressableScale>
            </View>
          </View>

          {progress && (
            <View
              style={[
                styles.uploadBar,
                { backgroundColor: colors.surface, borderColor: colors.hairline },
              ]}>
              <FileUploadProgress progress={progress} />
            </View>
          )}

          {failedImage && canUpload && !uploading && (!settings || !failedImage.cover) && (
            <View style={styles.retryUploadWrap}>
              <ActionButton
                label="重试上传"
                variant="secondary"
                disabled={saving}
                onPress={() => void selectImage(failedImage.cover, failedImage)}
                style={styles.retryUploadBtn}
              />
            </View>
          )}

          {editable && !preview && (
            <ScrollView
              horizontal
              keyboardShouldPersistTaps="always"
              style={styles.writingTools}
              contentContainerStyle={styles.toolGroup}
              showsHorizontalScrollIndicator={false}>
              {([...writingTools, ['undo', '撤销'], ['redo', '重做']] as const).map(([tool, label]) => {
                const disabled = uploading ||
                  (tool === 'undo' && !history.undo.length) || (tool === 'redo' && !history.redo.length);
                return (
                  <PressableScale
                    key={tool}
                    accessibilityRole="button"
                    accessibilityState={{ disabled }}
                    disabled={disabled}
                    onPress={() => void write(tool)}
                    style={styles.toolChip}>
                    <ThemedText themeColor={disabled ? 'textMuted' : 'text'} style={styles.toolChipText}>
                      {label}
                    </ThemedText>
                  </PressableScale>
                );
              })}
            </ScrollView>
          )}

          <View
            style={[
              styles.paper,
              { backgroundColor: colors.surface, borderColor: colors.hairline },
              cardShadow(isDark),
            ]}>
            <ScrollView
              ref={writingScroll}
              keyboardShouldPersistTaps="handled"
              importantForAccessibility={preview ? 'no-hide-descendants' : 'auto'}
              pointerEvents={preview ? 'none' : 'auto'}
              onScroll={(event) => { scrollOffset.current = event.nativeEvent.contentOffset.y; }}
              scrollEventThrottle={16}
              contentContainerStyle={styles.writing}>
              <TextInput
                accessibilityLabel="文章标题"
                placeholder="文章标题"
                placeholderTextColor={colors.textMuted}
                editable={editable}
                maxLength={200}
                multiline
                scrollEnabled={false}
                value={fields.title}
                onChangeText={(title) => update({ title })}
                style={[styles.titleInput, { color: colors.text }]}
              />
              <View style={[styles.slugRow, { borderBottomColor: colors.hairline }]}>
                <ThemedText type="code" themeColor="textMuted">
                  /
                </ThemedText>
                <TextInput
                  accessibilityLabel="Slug"
                  placeholder="url-slug"
                  placeholderTextColor={colors.textMuted}
                  editable={editable}
                  maxLength={200}
                  autoCapitalize="none"
                  autoCorrect={false}
                  value={fields.slug}
                  onChangeText={(slug) => update({ slug })}
                  style={[styles.slugInput, { color: colors.textSecondary }]}
                />
              </View>
              <TextInput
                ref={bodyInput}
                accessibilityLabel="Markdown 正文"
                placeholder="开始用 Markdown 写作…"
                placeholderTextColor={colors.textMuted}
                editable={editable}
                multiline
                scrollEnabled={false}
                value={fields.markdownContent}
                selection={pendingSelection}
                onSelectionChange={(event) => { selection.current = event.nativeEvent.selection; }}
                onChangeText={changeBody}
                style={[styles.bodyInput, { color: colors.text }]}
              />
            </ScrollView>

            {focused && preview && generation && (
              <ArticlePreview
                style={[styles.preview, { backgroundColor: colors.surface }]}
                title={fields.title}
                body={fields.markdownContent}
                articleId={existing?.articleId}
                generation={generation}
                localImages={localOnlyImages}
                dark={isDark}
                onSessionError={() => void restore()}
              />
            )}
          </View>

          {(editable || canPublish) && (
            <SafeAreaView
              edges={['bottom']}
              style={[styles.footer, { borderTopColor: colors.hairline, backgroundColor: colors.tabBar }]}>
              {editable && (
                <ActionButton
                  label={saving ? '正在保存' : online ? '更新线上' : '保存草稿'}
                  variant={canPublish ? 'secondary' : 'primary'}
                  loading={saving}
                  disabled={saving || createUncertain || uploading}
                  onPress={() => {
                    if (online) {
                      Keyboard.dismiss();
                      setConfirmLive(true);
                    } else {
                      void save();
                    }
                  }}
                  style={styles.footerButton}
                />
              )}
              {canPublish && (
                <ActionButton
                  label={retryPublish ? '重试发布' : '发布文章'}
                  variant="primary"
                  disabled={saving || createUncertain || uploading}
                  onPress={() => {
                    if (!fields.markdownContent.trim()) {
                      setNotice({ text: '发布前请填写正文', error: true });
                      return;
                    }
                    Keyboard.dismiss();
                    setConfirmPublish(true);
                  }}
                  style={styles.footerButton}
                />
              )}
            </SafeAreaView>
          )}
        </KeyboardAvoidingView>
      )}

      {settings && generation && (
        <ArticleSettings
          generation={generation}
          fields={fields}
          category={existing?.category ?? null}
          tags={existing?.tags ?? []}
          editable={editable}
          queryCategories={!!permissions?.includes('blog:category:query')}
          queryTags={!!permissions?.includes('blog:tag:query')}
          coverPreview={resolvedCoverPreview}
          uploadProgress={progress}
          coverUpload={canUploadCover ? {
            saving,
            uploading,
            label: existing ? '上传封面' : '保存草稿并上传',
            disabled: createUncertain,
            onPress: async () => {
              Keyboard.dismiss();
              const article = saved ?? await save();
              if (article) {
                await selectImage(true, undefined, article.data.articleId);
              }
            },
            retry: failedImage?.cover ? () => void selectImage(true, failedImage) : undefined,
            notice,
          } : undefined}
          onError={handleSessionError}
          update={update}
          close={() => setSettings(false)}
        />
      )}

      {confirmLive && (
        <ArticleSheet title="更新线上文章" compact close={() => setConfirmLive(false)}>
          <View style={[styles.infoBox, { backgroundColor: colors.commentSoft, borderColor: colors.commentBorder }]}>
            <ThemedText type="small" themeColor="comment">
              保存后会立即更新线上内容。
            </ThemedText>
          </View>
          <View style={styles.sheetRow}>
            <ActionButton
              label="取消"
              variant="secondary"
              onPress={() => setConfirmLive(false)}
              style={styles.footerButton}
            />
            <ActionButton
              label="确认更新"
              variant="primary"
              onPress={() => {
                setConfirmLive(false);
                void save();
              }}
              style={styles.footerButton}
            />
          </View>
        </ArticleSheet>
      )}

      {confirmPublish && (
        <ArticleSheet title="发布前确认" compact close={() => setConfirmPublish(false)}>
          <View
            style={[
              styles.summaryBox,
              { backgroundColor: colors.surface, borderColor: colors.hairline },
            ]}>
            <ThemedText type="heading">{fields.title || '未填写标题'}</ThemedText>
            <ThemedText type="small" themeColor="textSecondary">
              可见范围 · {fields.visibility === 1 ? '公开' : '私密'}
            </ThemedText>
            <ThemedText type="small" themeColor="textSecondary">
              来源 · {['原创', '转载', '翻译'][fields.articleType - 1]}
            </ThemedText>
            {fields.articleType !== 1 && (
              <ThemedText type="code" themeColor="textMuted" selectable>
                {fields.originalUrl || '未填写原文链接'}
              </ThemedText>
            )}
          </View>
          <View style={styles.sheetRow}>
            <ActionButton
              label="取消"
              variant="secondary"
              onPress={() => setConfirmPublish(false)}
              style={styles.footerButton}
            />
            <ActionButton
              label="确认发布"
              variant="primary"
              onPress={() => {
                setConfirmPublish(false);
                void save(true);
              }}
              style={styles.footerButton}
            />
          </View>
        </ArticleSheet>
      )}

      {showConflict && conflict && (
        <ArticleConflict
          base={savedFields}
          local={fields}
          latest={editableFields(conflict.data)}
          online={conflict.data.status === 1}
          banner={notice?.error ? notice.text : undefined}
          close={() => {
            setShowConflict(false);
            setConflictPublish(false);
          }}
          confirm={(merged) => {
            const shouldPublish = conflictPublish;
            setShowConflict(false);
            setConflictPublish(false);
            void save(shouldPublish, { base: conflict, fields: merged });
          }}
        />
      )}

      {leave && !allowLeave && (
        <ArticleSheet title="放弃未保存的修改？" compact dismissDisabled={saving} close={() => setLeave(null)}>
          <ThemedText type="small" themeColor="textSecondary">
            离开后，本次未保存的输入会丢失。
          </ThemedText>
          {editable && !online && !createUncertain && (
            <ActionButton
              label={saving ? '正在保存…' : '保存草稿并离开'}
              loading={saving}
              disabled={saving}
              onPress={async () => {
                const ok = await save();
                if (ok) {
                  setAllowLeave(true);
                } else {
                  setLeave(null);
                }
              }}
            />
          )}
          <View style={styles.sheetRow}>
            <ActionButton
              label="继续编辑"
              variant="secondary"
              disabled={saving}
              onPress={() => setLeave(null)}
              style={styles.footerButton}
            />
            <ActionButton
              label="放弃修改"
              variant="danger"
              disabled={saving}
              onPress={() => setAllowLeave(true)}
              style={styles.footerButton}
            />
          </View>
        </ArticleSheet>
      )}

      <ToastPill
        message={notice?.text}
        tone={notice?.error ? 'error' : 'success'}
        textPrefix={notice ? (notice.error ? '● ' : '✓ ') : undefined}
      />
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  page: {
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
  headerTitle: {
    flex: 1,
    textAlign: 'center',
  },
  headerSpacer: {
    minWidth: 64,
  },
  loadingWrap: {
    padding: 16,
    gap: 12,
  },
  paperSkeleton: {
    borderRadius: Radii.card,
    borderWidth: 1,
    padding: 18,
    gap: 12,
  },
  errorWrap: {
    padding: 16,
  },
  errorCard: {
    borderRadius: Radii.card,
    borderWidth: 1,
    padding: 16,
    gap: 12,
  },
  statusStrip: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 8,
    paddingHorizontal: 18,
    paddingTop: 10,
    paddingBottom: 6,
  },
  statusLeft: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
    flexShrink: 1,
    minWidth: 0,
  },
  statusDot: {
    width: 6,
    height: 6,
    borderRadius: 99,
  },
  toolbar: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    alignItems: 'center',
    justifyContent: 'space-between',
    marginHorizontal: 16,
    marginBottom: 10,
    padding: 4,
    borderRadius: 14,
    borderWidth: 1,
    gap: 6,
  },
  toolGroup: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 4,
  },
  toolChip: {
    minHeight: 48,
    minWidth: 48,
    paddingHorizontal: 12,
    borderRadius: 10,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 5,
  },
  toolChipText: {
    fontSize: 13,
    fontWeight: '600',
  },
  uploadBar: {
    marginHorizontal: 16,
    marginBottom: 10,
    padding: 11,
    borderRadius: Radii.control,
    borderWidth: 1,
    gap: 8,
  },
  retryUploadWrap: {
    marginHorizontal: 16,
    marginBottom: 10,
  },
  retryUploadBtn: {
    minHeight: 48,
  },
  paper: {
    flex: 1,
    marginHorizontal: 16,
    marginBottom: 12,
    borderRadius: Radii.card,
    borderWidth: 1,
  },
  writing: {
    padding: 18,
    gap: 10,
  },
  writingTools: {
    flexGrow: 0,
    marginHorizontal: 16,
    marginBottom: 6,
  },
  titleInput: {
    minHeight: 48,
    fontSize: 22,
    lineHeight: 30,
    fontWeight: '700',
    letterSpacing: -0.4,
    textAlignVertical: 'top',
    padding: 0,
  },
  slugRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 4,
    borderBottomWidth: StyleSheet.hairlineWidth,
    paddingBottom: 4,
  },
  slugInput: {
    flex: 1,
    minHeight: 48,
    fontFamily: Fonts.mono,
    fontSize: 13,
    padding: 0,
  },
  bodyInput: {
    minHeight: 280,
    fontFamily: Fonts.mono,
    fontSize: 14,
    lineHeight: 24,
    textAlignVertical: 'top',
    padding: 0,
    paddingTop: 4,
  },
  preview: {
    position: 'absolute',
    top: 0,
    right: 0,
    bottom: 0,
    left: 0,
    borderRadius: Radii.card,
    overflow: 'hidden',
  },
  footer: {
    flexDirection: 'row',
    gap: 10,
    borderTopWidth: StyleSheet.hairlineWidth,
    paddingHorizontal: 16,
    paddingTop: 12,
    paddingBottom: 14,
  },
  footerButton: {
    flex: 1,
  },
  infoBox: {
    borderRadius: Radii.control,
    borderWidth: 1,
    padding: 12,
  },
  summaryBox: {
    borderRadius: Radii.control,
    borderWidth: 1,
    padding: 14,
    gap: 6,
  },
  sheetRow: {
    flexDirection: 'row',
    gap: 10,
    marginTop: 4,
  },
});
