import { router, useLocalSearchParams, usePreventRemove } from 'expo-router';
import { SymbolView } from 'expo-symbols';
import { useCallback, useEffect, useRef, useState } from 'react';
import {
  ActivityIndicator,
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
import { isSessionEnded, SessionError, sessionErrorText } from '@/lib/api-client';
import { useSession } from '@/session/session';

import { ArticleConflict } from './article-conflict';
import { ArticlePreview } from './article-preview';
import { ArticleSettings } from './article-settings';
import { ArticleSheet } from './article-sheet';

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

export default function ArticleEditorRoute() {
  const { id } = useLocalSearchParams<{ id?: string }>();
  const { state } = useSession();
  if (state.phase !== 'ready') return null;
  return <ArticleEditor key={`${state.account.generation}:${id ?? 'new'}`} id={id} />;
}

function ArticleEditor({ id }: { id?: string }) {
  const colors = useTheme();
  const isDark = useColorScheme() === 'dark';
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
  const [imageTarget, setImageTarget] = useState(false);
  const [uploading, setUploading] = useState(false);
  const [failedImage, setFailedImage] = useState<ImageSelection>();
  const [localImages, setLocalImages] = useState<Record<string, string>>({});
  const [preview, setPreview] = useState(false);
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
  const editable = existing
    ? !existing.deletedAt &&
      (updateScope === 'ALL' || (updateScope === 'SELF' && existing.authorId === account?.user.userId))
    : !id && !!permissions?.includes('blog:article:create');
  const canPublish =
    !online &&
    !existing?.deletedAt &&
    (publishScope === 'ALL' ||
      (publishScope === 'SELF' && (!existing || existing.authorId === account?.user.userId))) &&
    (!!existing || editable);
  const canUpload = editable && !!existing && !!permissions?.includes('blog:file:upload');
  const localOnlyImages = Object.fromEntries(
    Object.entries(localImages).filter(
      ([target]) => savedFields.coverUrl !== target && !savedFields.markdownContent.includes(`](${target})`),
    ),
  );

  const handleSessionError = useCallback(
    (error: unknown) => {
      if (isSessionEnded(error)) void restore();
    },
    [restore],
  );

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

  function update(changes: Partial<ArticleFields>) {
    setFields((current) => ({ ...current, ...changes }));
    if (!createUncertain) setNotice(undefined);
  }

  async function selectImage(cover: boolean, retry?: ImageSelection) {
    if (!generation || !existing || !canUpload || inFlight.current) return;
    inFlight.current = true;
    setUploading(true);
    let selection = retry;
    try {
      const uri = retry?.uri ?? (await pickArticleImage(generation));
      if (!uri) return;
      selection = { uri, cover };
      setFailedImage(undefined);
      setNotice(undefined);
      const fileId = await uploadArticleImage(generation, uri, cover);
      const path = `/api/v1/blog/articles/${existing.articleId}/files/${fileId}/content`;
      setLocalImages((current) => ({ ...current, [path]: uri }));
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
      }
      setNotice({
        text: publish ? '文章已发布' : confirmed.data.status === 1 ? '线上文章已更新' : '草稿已保存',
      });
    } catch (error) {
      handleSessionError(error);
      if (publishing) setRetryPublish(true);
      if (confirmed && error instanceof SessionError && error.status === 412) {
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

  const statusText =
    (online
      ? '线上文章'
      : existing?.status === 2
        ? `已下架 #${existing.articleId}`
        : existing
          ? `草稿 #${existing.articleId}`
          : '新建草稿') + (dirty ? ' · 未保存' : existing ? ' · 已同步' : '');

  return (
    <SafeAreaView edges={['top', 'left', 'right']} style={[styles.page, { backgroundColor: colors.background }]}>
      <View style={[styles.header, { borderBottomColor: colors.hairline, backgroundColor: colors.glass }]}>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="返回"
          onPress={() => {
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
            {saved?.revision && (
              <ThemedText type="code" themeColor="textMuted" numberOfLines={1} style={styles.revText}>
                {saved.revision}
              </ThemedText>
            )}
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
                    onPress={() => {
                      if (mode) Keyboard.dismiss();
                      setPreview(mode);
                    }}
                    style={[
                      styles.toolChip,
                      active && { backgroundColor: colors.text },
                    ]}>
                    <ThemedText
                      style={[
                        styles.toolChipText,
                        { color: active ? colors.textOnPrimary : colors.textSecondary },
                      ]}>
                      {mode ? '预览' : '编辑'}
                    </ThemedText>
                  </PressableScale>
                );
              })}
            </View>

            <View style={styles.toolGroup}>
              {canUpload && (
                <PressableScale
                  accessibilityRole="button"
                  disabled={saving || uploading}
                  pressedScale={0.95}
                  reboundScale={1.02}
                  onPress={() => {
                    Keyboard.dismiss();
                    setImageTarget(true);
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

          {uploading && (
            <View
              style={[
                styles.uploadBar,
                { backgroundColor: colors.surface, borderColor: colors.hairline },
              ]}
              accessibilityLiveRegion="polite">
              <View style={styles.uploadRow}>
                <ActivityIndicator size="small" color={colors.text} />
                <ThemedText type="caption" themeColor="textSecondary">
                  正在处理图片
                </ThemedText>
              </View>
              <View style={[styles.uploadTrack, { backgroundColor: colors.backgroundElement }]}>
                <View style={[styles.uploadFill, { backgroundColor: colors.text }]} />
              </View>
            </View>
          )}

          {failedImage && canUpload && !uploading && (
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

          <ScrollView
            keyboardShouldPersistTaps="handled"
            style={[
              styles.paper,
              { backgroundColor: colors.surface, borderColor: colors.hairline },
              cardShadow(isDark),
              preview && styles.hidden,
            ]}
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
              accessibilityLabel="Markdown 正文"
              placeholder="开始用 Markdown 写作…"
              placeholderTextColor={colors.textMuted}
              editable={editable}
              multiline
              scrollEnabled={false}
              value={fields.markdownContent}
              onChangeText={(markdownContent) => update({ markdownContent })}
              style={[styles.bodyInput, { color: colors.text }]}
            />
          </ScrollView>

          {preview && generation && (
            <ScrollView
              style={[
                styles.paper,
                { backgroundColor: colors.surface, borderColor: colors.hairline },
                cardShadow(isDark),
              ]}
              contentContainerStyle={styles.writing}>
              <ThemedText style={styles.previewTitle}>{fields.title || '未填写标题'}</ThemedText>
              <ArticlePreview
                body={fields.markdownContent}
                articleId={existing?.articleId}
                generation={generation}
                localImages={localOnlyImages}
                onError={handleSessionError}
              />
            </ScrollView>
          )}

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

      {imageTarget && (
        <ArticleSheet title="插图" compact close={() => setImageTarget(false)}>
          <ActionButton
            label="插入正文"
            variant="primary"
            onPress={() => {
              setImageTarget(false);
              void selectImage(false);
            }}
          />
          <ActionButton
            label="设为封面"
            variant="secondary"
            onPress={() => {
              setImageTarget(false);
              void selectImage(true);
            }}
          />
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
          close={() => setShowConflict(false)}
          confirm={(merged) => {
            setShowConflict(false);
            void save(false, { base: conflict, fields: merged });
          }}
        />
      )}

      {leave && !allowLeave && (
        <ArticleSheet title="放弃未保存的修改？" compact close={() => setLeave(null)}>
          <ThemedText type="small" themeColor="textSecondary">
            离开后，本次未保存的输入会丢失。
          </ThemedText>
          <View style={styles.sheetRow}>
            <ActionButton
              label="继续编辑"
              variant="secondary"
              onPress={() => setLeave(null)}
              style={styles.footerButton}
            />
            <ActionButton
              label="放弃修改"
              variant="danger"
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
  revText: {
    maxWidth: 140,
    fontSize: 11,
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
  uploadRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  uploadTrack: {
    height: 4,
    borderRadius: 99,
    overflow: 'hidden',
  },
  uploadFill: {
    width: '62%',
    height: '100%',
    borderRadius: 99,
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
  titleInput: {
    minHeight: 48,
    fontSize: 22,
    lineHeight: 30,
    fontWeight: '700',
    letterSpacing: -0.4,
    textAlignVertical: 'top',
    padding: 0,
  },
  previewTitle: {
    fontSize: 22,
    lineHeight: 30,
    fontWeight: '700',
    letterSpacing: -0.4,
    marginBottom: 6,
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
  hidden: {
    display: 'none',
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
