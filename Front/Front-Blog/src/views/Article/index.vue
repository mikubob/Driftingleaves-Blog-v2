<script setup>
/**
 * 文章详情
 * 加载正文后更新头图和浏览记录，处理点赞、评论回复及阅读进度。
 */
import { computed, inject, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getArticle, getArticleLike, setArticleLike } from '@/api/article.js'
import { postComment } from '@/api/discussion.js'
import { session, can } from '@/stores/session.js'
import { useResource } from '@/composables/useResource.js'
import { useDiscussionForm } from '@/composables/useDiscussionForm.js'
import { useArticleAnchors } from '@/composables/useArticleAnchors.js'
import { articlePath, formatDate } from '@/utils/format.js'
import { recordPage } from '@/utils/tracking.js'
import MarkdownPreview from '@/components/article/MarkdownPreview.vue'
import CaptchaField from '@/components/auth/CaptchaField.vue'
import DiscussionList from '@/components/discussion/DiscussionList.vue'
import LoadFailure from '@/components/common/LoadFailure.vue'
import TableOfContents from '@/components/article/TableOfContents.vue'
import EmojiPicker from '@/components/discussion/EmojiPicker.vue'
import RollingNumber from '@/components/common/RollingNumber.vue'
const route = useRoute()
const router = useRouter()
const { articleCover, articleTitle, articleMeta, articleDescription } = inject('setHero')
const resource = useResource(() => route.params.slug, async (signal) => {
  const { data } = await getArticle(route.params.slug, signal)
  // 路由切换后丢弃上一页的结果，避免更新头图或重复记录浏览。
  if (!signal.aborted) {
    articleTitle.value = data.title
    articleCover.value = data.coverUrl || ''
    articleMeta.value = formatDate(data.publishTime) + ' · ' + data.author.nickname + ' · ' + data.wordCount + ' 字 · ' + data.readingMinutes + ' 分钟'
    articleDescription.value = data.summary || data.title
    recordPage(articlePath(data), data.title, data.articleId)
  }
  return data
})
const article = computed(() => resource.data)
const loading = computed(() => resource.loading)
const articleUnavailable = computed(() => resource.errorStatus === 404)
const like = useResource([() => article.value?.articleId, () => session.user?.userId], async (signal) => {
  if (!article.value || !session.user) {
    return null
  }
  return (await getArticleLike(article.value.articleId, signal)).data
})
const liked = computed(() => like.data?.liked || false)
const likeReady = computed(() => !!like.data)
const liking = ref(false)
const showLikeBurst = ref(false)
const likeLabel = computed(() => {
  if (!session.user) {
    return '登录后点赞'
  }
  return liked.value ? '取消点赞' : '点赞'
})

/**
 * 切换文章点赞状态并同步服务端计数。
 * @param {MouseEvent} event 点赞按钮点击事件
 * @returns {Promise<void>}
 */
async function toggleLike(event) {
  if (!session.user) {
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  // 1. 拦截无权限或重复点击，状态未知时只重新查询。
  if (!can('blog:article:like') || liking.value || like.loading) {
    return
  }
  if (!likeReady.value) {
    await like.reload()
    if (like.error) {
      ElMessage.error(like.error)
    }
    return
  }
  event.currentTarget.animate?.(
    [
      { transform: 'scale(1)' },
      { transform: 'scale(.88)' },
      { transform: 'scale(1.06)' },
      { transform: 'scale(1)' },
    ],
    { duration: 360, easing: 'ease-out' }
  )
  // 2. 提交目标状态，以响应中的点赞结果和总数更新页面。
  const shouldLike = !liked.value
  liking.value = true
  try {
    const { data } = await setArticleLike(article.value.articleId, shouldLike)
    showLikeBurst.value = shouldLike && data.liked
    like.data = data
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    liking.value = false
  }
}

const captcha = ref(null)
const commentTextareaRef = ref(null)
const { form: commentForm, errors, contentLength, validateContent, insertEmoji: insertCommentEmoji, resetForm } = useDiscussionForm(commentTextareaRef)
const replyTarget = ref(null)
const submitting = ref(false)
const refresh = ref(0)
// 切换账号时清空尚未发送的内容，避免沿用上一位用户的回复目标。
watch(() => session.user?.userId, () => {
  resetForm()
  replyTarget.value = null
  showLikeBurst.value = false
})
function startReply(item) {
  replyTarget.value = item
  commentTextareaRef.value?.focus()
}
function cancelReply() {
  replyTarget.value = null
}
/**
 * 提交评论或回复，失败时保留正文。
 * @returns {Promise<void>}
 */
async function handleSubmitComment() {
  // 1. 校验正文并阻止重复提交。
  if (submitting.value || !validateContent()) {
    return
  }
  submitting.value = true
  try {
    const body = { content: commentForm.value.content.trim(), parentId: replyTarget.value?.id || null }
    const result = await postComment(article.value.articleId, body, captcha.value.getValue())
    // 2. 提交成功后才清空输入和回复目标。
    resetForm()
    replyTarget.value = null
    refresh.value += 1
    ElMessage.success(result.data.status === 0 ? '评论已提交，正在等待审核' : '评论已发表')
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    // 3. 无论提交结果如何，下次都使用新题目。
    captcha.value?.refresh()
    submitting.value = false
  }
}
/**
 * 复制文章链接。
 * @returns {Promise<void>}
 */
async function copyLink() {
  try {
    await navigator.clipboard.writeText(window.location.href)
    ElMessage.success('链接已复制')
  } catch {
    ElMessage.error('复制失败')
  }
}

const readingProgress = ref(0)
const articleContentRef = ref(null)
const { onContentRendered, onAnchorClick } = useArticleAnchors(articleContentRef)
let progressFrame = 0
/**
 * 根据正文滚动位置更新阅读进度。
 * @returns {void}
 */
function updateReadingProgress() {
  if (progressFrame) {
    return
  }
  progressFrame = requestAnimationFrame(() => {
    progressFrame = 0
    const element = articleContentRef.value
    if (!element) {
      return
    }
    const top = window.scrollY + element.getBoundingClientRect().top
    const header = document.querySelector('.site-header')?.getBoundingClientRect().height || 58
    const start = Math.max(0, top - header - 16)
    const end = top + element.scrollHeight - window.innerHeight + 80
    readingProgress.value = Math.min(100, Math.max(0, (window.scrollY - start) / Math.max(1, end - start) * 100))
  })
}
watch(() => article.value?.markdownContent, () => {
  onContentRendered()
  updateReadingProgress()
}, { flush: 'post' })
onMounted(() => {
  window.addEventListener('scroll', updateReadingProgress, { passive: true })
  window.addEventListener('resize', updateReadingProgress)
})
onUnmounted(() => {
  window.removeEventListener('scroll', updateReadingProgress)
  window.removeEventListener('resize', updateReadingProgress)
  cancelAnimationFrame(progressFrame)
})
</script>

<template>
  <div class="article-page">
    <div v-if="loading" class="loading-wrap">
      <div class="skeleton-line w60" style="height: 28px; margin-bottom: 16px" />
      <div class="skeleton-line w40" style="margin-bottom: 24px" />
      <div v-for="i in 6" :key="i" class="skeleton-line w90" />
    </div>
    <template v-else-if="article">
      <div class="reading-progress" aria-hidden="true">
        <div class="reading-progress-track">
          <div class="reading-progress-bar" :style="{ transform: `scaleX(${readingProgress / 100})` }" />
        </div>
      </div>
      <div class="article-layout">
        <aside class="article-sidebar">
          <TableOfContents :markdown="article.markdownContent" :progress="readingProgress" />
        </aside>
        <!-- 左侧: 文章内容 -->
        <div class="article-main">
          <div class="article-card">
            <!-- 文章概要 -->
            <div v-if="article.summary" class="article-summary-block">
              <i class="iconfont icon-guidang" />
              <p>{{ article.summary }}</p>
            </div>
            <!-- 正文 -->
            <div ref="articleContentRef" class="article-content" @click.capture="onAnchorClick">
              <MarkdownPreview
                :markdown="article.markdownContent"
                class="article-body"
                @rendered="onContentRendered"
              />
            </div>
            <!-- 点赞 + 转发 -->
            <div class="article-actions-inline">
              <button
                type="button"
                class="like-wrapper"
                :aria-pressed="liked"
                :aria-label="likeLabel"
                :aria-disabled="liking"
                :disabled="liking"
                :title="likeReady || !session.user ? likeLabel : '读取点赞状态，失败可点击重试'"
                @click="toggleLike"
              >
                <svg viewBox="0 0 24 24" stroke="currentColor" stroke-width="2" stroke-linecap="round"
                  stroke-linejoin="round" fill="none" aria-hidden="true">
                  <path id="article-heart" d="M12 20s-7.5-4.6-7.5-10.2A4.2 4.2 0 0 1 12 7.3a4.2 4.2 0 0 1 7.5 2.5C19.5 15.4 12 20 12 20z" />
                  <use href="#article-heart" class="heart-fill" fill="currentColor" />
                </svg>
                <span v-if="showLikeBurst && liked" class="like-burst" aria-hidden="true">
                  <span
                    v-for="index in 8"
                    :key="index"
                    class="like-particle"
                    :style="{ '--angle': index * 45 + 22.5 + 'deg' }"
                    @animationend="showLikeBurst = false"
                  />
                </span>
              </button>
              <RollingNumber class="like-count" :value="like.data?.likeCount ?? article.likeCount" />
              <button type="button" class="action-icon" @click="copyLink" title="复制链接">
                <i class="iconfont icon-zhuanfa" />
              </button>
            </div>
            <p v-if="like.error" role="alert">
              {{ like.error }}
              <button type="button" @click="like.reload">重试</button>
            </p>
            <!-- 上下篇 -->
            <div v-if="article.prevArticle || article.nextArticle" class="article-nav">
              <router-link
                v-if="article.prevArticle"
                :to="`/articles/${article.prevArticle.slug}`"
                class="nav-prev"
              >
                <i class="iconfont icon-arrow-left" />
                <span>{{ article.prevArticle.title }}</span>
              </router-link>
              <div v-else />
              <router-link
                v-if="article.nextArticle"
                :to="`/articles/${article.nextArticle.slug}`"
                class="nav-next"
              >
                <span>{{ article.nextArticle.title }}</span>
                <i class="iconfont icon-arrow-right" />
              </router-link>
            </div>
          </div>
          <!-- 相关文章 -->
          <div v-if="article.relatedArticles?.length" class="related-card">
            <h3 class="section-title">相关文章</h3>
            <ul class="related-list">
              <li v-for="r in article.relatedArticles" :key="r.articleId">
                <router-link :to="`/articles/${r.slug}`">{{
                  r.title
                }}</router-link>
              </li>
            </ul>
          </div>
          <!-- 评论区 -->
          <div class="comment-card">
            <h3 class="section-title">
              <i class="iconfont icon-pinglun" />
              评论 (
              {{ article.commentCount }}
              )
            </h3>
            <p v-if="!session.user">
              <router-link :to="{ path: '/login', query: { redirect: route.fullPath } }">登录后发表评论 →</router-link>
            </p>
            <p v-else-if="article.allowComment !== 1">这篇文章已关闭新评论。</p>
            <p v-else-if="!can('blog:comment:create')">当前账号没有评论权限。</p>
            <fieldset v-else class="comment-form" :disabled="submitting">
              <div v-if="replyTarget" class="reply-hint">
                <span class="reply-label">回复</span>
                <strong>{{ replyTarget.nickname }}</strong>
                <button type="button" class="cancel-reply" @click="cancelReply">取消回复</button>
              </div>
              <div class="textarea-wrap">
                <textarea
                  ref="commentTextareaRef"
                  v-model="commentForm.content"
                  aria-label="评论正文"
                  placeholder="写下你的想法..."
                  :class="[
                    'form-textarea',
                    { 'form-textarea-error': errors.content }
                  ]"
                  rows="4"
                  @blur="validateContent"
                />
                <p v-if="errors.content" class="error-text">{{ errors.content }}</p>
                <div class="char-counter-line" :class="{ 'over-limit': contentLength > 2000 }">
                  {{ contentLength }}
                  /2000
                </div>
              </div>
              <CaptchaField ref="captcha" arithmetic :disabled="submitting" />
              <div class="form-options">
                <div class="form-actions">
                  <EmojiPicker @select="insertCommentEmoji">
                    <template #trigger>
                      <i class="iconfont icon-talk_emjio" />
                    </template>
                  </EmojiPicker>
                  <button class="form-submit" :disabled="submitting || !captcha?.ready" @click="handleSubmitComment">
                    <span v-if="submitting">提交中...</span>
                    <span v-else>发表评论</span>
                  </button>
                </div>
              </div>
            </fieldset>
            <!-- 评论树 -->
            <DiscussionList
              :key="refresh"
              kind="comments"
              :article-id="article.articleId"
              :article-author-id="article.author.userId"
              :allow-reply="article.allowComment === 1 && !submitting"
              @reply="startReply"
            />
          </div>
        </div>
      </div>
    </template>
    <LoadFailure
      v-else
      :title="articleUnavailable ? '文章不可用' : '文章加载失败'"
      :description="articleUnavailable ? '这篇文章可能已被删除或不再公开。' : resource.error"
      :return-to="articleUnavailable ? { name: 'home' } : undefined"
      @retry="resource.reload"
    />
  </div>
</template>

<style scoped>
.article-page {
  width: 100%;
}

.reading-progress {
  position: fixed;
  top: 58px;
  left: 0;
  right: 0;
  z-index: 99;
  height: 4px;
  pointer-events: none;
}

.reading-progress-track {
  width: 100%;
  height: 100%;
  background: var(--blog-hairline);
  backdrop-filter: blur(8px);
  overflow: hidden;
}

.reading-progress-bar {
  width: 100%;
  height: 100%;
  transform-origin: left center;
  background: var(--blog-accent);
  transition: transform 0.12s linear;
}

.loading-wrap {
  padding: 20px 0;
}
.skeleton-line {
  height: 14px;
  background: var(--blog-hover);
  border-radius: 4px;
  margin-bottom: 10px;
}
.w60 {
  width: 60%;
}
.w40 {
  width: 40%;
}
.w90 {
  width: 90%;
}

/* 正文在宽屏和目录并排，窄屏在正文前展示目录。 */
.article-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 280px;
  gap: 24px;
  align-items: start;
  max-width: 1080px;
  margin: 0 auto;
}
.article-layout:not(:has(.toc-card)) {
  grid-template-columns: minmax(0, 1fr);
  max-width: 784px;
}
.article-main {
  grid-column: 1;
  grid-row: 1;
  min-width: 0;
}
.article-sidebar {
  grid-column: 2;
  grid-row: 1;
  min-width: 0;
  position: sticky;
  top: 80px;
}
.article-sidebar:not(:has(.toc-card)) {
  display: none;
}

/* 卡片 */
.article-card,
.related-card,
.comment-card {
  background: var(--blog-card);
  border-radius: 16px;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.04);
  border: 1px solid var(--blog-border);
  padding: 32px;
  margin-bottom: 16px;
}

/* 文章概要 */
.article-summary-block {
  display: flex;
  gap: 12px;
  align-items: flex-start;
  padding: 16px;
  background: var(--blog-hover);
  border-radius: 6px;
  border-left: 3px solid var(--blog-accent);
  margin-bottom: 24px;
  font-size: 14px;
  color: var(--blog-text2);
  line-height: 1.7;
}
.article-summary-block .iconfont {
  font-size: 16px;
  color: var(--blog-text3);
  margin-top: 2px;
  flex-shrink: 0;
}
.article-summary-block p {
  margin: 0;
}

.article-content {
  max-inline-size: 720px;
  margin-inline: auto;
  overflow-wrap: anywhere;
}

.article-content :deep(h1),
.article-content :deep(h2),
.article-content :deep(h3),
.article-content :deep(h4),
.article-content :deep(h5),
.article-content :deep(h6) {
  scroll-margin-top: 90px;
}

/* 点赞+转发 */
.article-actions-inline {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 24px;
  padding-top: 16px;
  border-top: 1px solid var(--blog-border);
}
.action-icon,
.like-wrapper {
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  padding: 0;
  border: 1px solid var(--blog-border);
  border-radius: 50%;
  corner-shape: round;
  color: var(--blog-text2);
  background: var(--blog-card);
  box-shadow: 0 2px 4px rgb(0 0 0 / 7%);
  cursor: pointer;
  transition: color 180ms, background 180ms, border-color 180ms, box-shadow 180ms;
}
.action-icon:focus-visible,
.like-wrapper:focus-visible {
  outline: 2px solid var(--blog-accent);
  outline-offset: 3px;
}
.action-icon:hover {
  color: var(--blog-text);
  background: var(--blog-hover);
}
.action-icon .iconfont {
  font-size: 16px;
}
.like-count {
  margin-left: -4px;
  font-size: 14px;
  font-variant-numeric: tabular-nums;
  color: var(--blog-text2);
}
.like-wrapper {
  position: relative;
  --heart-color: #d63b61;
}
html.dark .like-wrapper {
  --heart-color: #ff829e;
}
.like-wrapper:disabled {
  cursor: wait;
}
.like-wrapper:hover,
.like-wrapper[aria-pressed='true'] {
  color: var(--heart-color);
  background: color-mix(in srgb, currentColor 9%, var(--blog-card));
  border-color: color-mix(in srgb, currentColor 32%, var(--blog-border));
  box-shadow: 0 2px 8px color-mix(in srgb, currentColor 14%, transparent);
}
.like-wrapper svg {
  width: 26px;
  height: 26px;
}
.heart-fill {
  transform-box: fill-box;
  transform-origin: center;
  transform: scale(0);
  transition: transform .45s cubic-bezier(.3, 1.8, .5, 1);
}
.like-wrapper[aria-pressed='true'] .heart-fill {
  transform: scale(1);
}
.like-burst,
.like-burst::before {
  position: absolute;
  inset: 0;
  pointer-events: none;
}
.like-burst::before {
  content: '';
  border: 2px solid color-mix(in srgb, currentColor 60%, transparent);
  border-radius: 50%;
  corner-shape: round;
  animation: like-ring 550ms ease-out forwards;
}
.like-particle {
  --radius: 34px;
  position: absolute;
  inset: 0;
  margin: auto;
  width: 5px;
  height: 5px;
  border-radius: 50%;
  corner-shape: round;
  background: currentColor;
  rotate: var(--angle);
  animation: like-scatter 620ms cubic-bezier(.2, .7, .3, 1) forwards;
}
.like-particle:nth-child(even) {
  --radius: 44px;
  background: color-mix(in srgb, currentColor 70%, var(--blog-card));
}
@keyframes like-ring {
  from {
    transform: scale(.5);
    opacity: 1;
  }
  to {
    transform: scale(1.6);
    opacity: 0;
  }
}
@keyframes like-scatter {
  from {
    transform: translateX(12px);
    opacity: 1;
  }
  to {
    transform: translateX(var(--radius)) scale(0);
    opacity: 0;
  }
}

/* 上下篇 */
.article-nav {
  display: flex;
  justify-content: space-between;
  gap: 16px;
  margin-top: 20px;
  padding-top: 20px;
  border-top: 1px solid var(--blog-border);
  font-size: 14px;
}
.nav-prev,
.nav-next {
  display: flex;
  align-items: center;
  gap: 6px;
  color: var(--blog-text2);
  text-decoration: none;
  max-width: 48%;
  transition: color 0.15s;
}
.nav-prev:hover,
.nav-next:hover {
  color: var(--blog-text);
}
.nav-next {
  margin-left: auto;
  text-align: right;
}

/* 相关文章 */
.section-title {
  font-size: 16px;
  font-weight: 700;
  margin: 0 0 14px;
  color: var(--blog-text);
  display: flex;
  align-items: center;
  gap: 6px;
}
.section-title .iconfont {
  font-size: 16px;
}
.related-list {
  list-style: none;
  padding: 0;
  margin: 0;
}
.related-list li {
  padding: 6px 0;
  border-bottom: 1px dashed var(--blog-border);
  font-size: 14px;
}
.related-list a {
  color: var(--blog-text2);
  text-decoration: none;
}
.related-list a:hover {
  color: var(--blog-text);
}

/* 评论表单 */
.comment-form {
  margin-bottom: 24px;
}
.reply-hint {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  color: var(--blog-text2);
  margin-bottom: 8px;
  padding: 8px 12px;
  background: var(--blog-hover);
  border-radius: 6px;
}
.reply-label {
  flex-shrink: 0;
}
.reply-hint strong {
  flex: 1;
  min-width: 0;
  overflow-wrap: anywhere;
}
.cancel-reply {
  flex-shrink: 0;
  white-space: nowrap;
  margin-left: auto;
  padding: 3px 8px;
  border: 1px solid var(--blog-border);
  border-radius: 4px;
  background: var(--blog-card);
  color: var(--blog-text2);
  font: inherit;
  font-size: 12px;
  cursor: pointer;
}
.form-row {
  display: flex;
  gap: 8px;
  margin-bottom: 8px;
  align-items: flex-start;
}
.form-field {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}
.input-with-icon {
  position: relative;
  display: flex;
  align-items: center;
}
.input-icon {
  position: absolute;
  left: 10px;
  font-size: 14px;
  color: var(--blog-text3);
  pointer-events: none;
  z-index: 1;
}
.input-with-icon .form-input {
  padding-left: 32px;
  width: 100%;
}
.captcha-wrap {
  min-width: 0;
}
.captcha-refresh {
  position: absolute;
  right: 8px;
  font-size: 16px;
  color: var(--blog-text3);
  cursor: pointer;
  user-select: none;
  transition: color 0.15s;
}
.captcha-refresh:hover {
  color: var(--blog-text);
}
.captcha-tip {
  position: absolute;
  top: -28px;
  left: 32px;
  font-size: 12px;
  color: var(--blog-text);
  background: var(--blog-card);
  padding: 2px 10px;
  border-radius: 4px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.12);
  border: 1px solid var(--blog-border);
  white-space: nowrap;
  z-index: 10;
  pointer-events: none;
  font-weight: 600;
}
.form-input {
  flex: 1;
  border: 1px solid var(--blog-border);
  border-radius: 6px;
  padding: 8px 12px;
  font-size: 13px;
  outline: none;
  font-family: inherit;
  background: var(--blog-card);
  box-sizing: border-box;
}
.form-input:focus {
  border-color: var(--blog-text);
}
.form-input-error,
.form-input-error:focus {
  border-color: var(--blog-error-text);
}
.textarea-wrap {
  margin-bottom: 8px;
}
.form-textarea {
  width: 100%;
  border: 1px solid var(--blog-control-border);
  border-radius: 6px;
  padding: 10px 12px;
  font-size: 13px;
  resize: vertical;
  outline: none;
  font-family: inherit;
  box-sizing: border-box;
  background: var(--blog-card);
}
.form-textarea:focus {
  border-color: var(--blog-text);
}
.form-textarea-error,
.form-textarea-error:focus {
  border-color: var(--blog-error-text);
}
.error-text {
  color: var(--blog-error-text);
  font-size: 12px;
  margin: 4px 0 0;
  line-height: 1.4;
}
.char-counter-line {
  text-align: right;
  font-size: 12px;
  color: var(--blog-text3);
  margin-top: 4px;
}
.char-counter-line.over-limit {
  color: var(--blog-error-text);
}
.form-options {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}
.form-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-left: auto;
}
.option-check {
  display: flex;
  align-items: center;
  gap: 4px;
  font-size: 13px;
  color: var(--blog-text2);
  cursor: pointer;
}
.option-check input[type='checkbox'] {
  accent-color: var(--blog-text);
}
.form-submit {
  background: var(--el-color-primary);
  color: var(--blog-primary-ink);
  border: none;
  padding: 8px 24px;
  font-size: 13px;
  cursor: pointer;
  border-radius: 6px;
  font-family: inherit;
  margin-left: auto;
  transition: background 0.15s;
}
.form-submit:hover:not(:disabled) {
  background: var(--el-color-primary-light-3);
}
.form-submit:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
html.dark .form-submit:disabled {
  opacity: 1;
  color: var(--blog-disabled-text);
  background: var(--blog-disabled-bg);
}

/* 评论树 */
.comment-tree {
  margin-top: 4px;
}
.comment-item {
  display: flex;
  gap: 12px;
  padding: 16px 0;
  border-bottom: 1px solid var(--blog-border);
}
.comment-item.child {
  padding: 12px 0;
  border-bottom: 1px dashed var(--blog-border);
}
.comment-children {
  margin-top: 8px;
  padding-left: 4px;
  border-left: 2px solid var(--blog-border);
}

/* 头像 */
.c-avatar {
  flex-shrink: 0;
  width: 40px;
  height: 40px;
}
.c-avatar-sm {
  width: 32px;
  height: 32px;
}
.c-avatar-img {
  width: 100%;
  height: 100%;
  border-radius: 50%;
  object-fit: cover;
  border: 2px solid var(--blog-border);
}
.c-avatar-letter {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
  border-radius: 50%;
  background: var(--blog-hover);
  color: var(--blog-text2);
  font-size: 16px;
  font-weight: 700;
  font-family: var(--blog-serif);
  user-select: none;
}
.c-avatar-sm .c-avatar-letter {
  font-size: 13px;
}

.c-main {
  flex: 1;
  min-width: 0;
}
.c-head {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.c-nick {
  font-size: 14px;
  font-weight: 700;
  color: var(--blog-text);
}
.c-badge {
  font-size: 10px;
  background: var(--el-color-primary);
  color: var(--blog-primary-ink);
  padding: 1px 5px;
  border-radius: 3px;
  font-weight: 600;
}
.c-reply-to {
  font-size: 12px;
  color: var(--blog-text3);
}
.c-pending {
  font-size: 10px;
  color: var(--blog-warning-text);
  background: var(--blog-warning-bg);
  padding: 1px 6px;
  border-radius: 3px;
  font-weight: 500;
}
.reply-icon {
  display: inline-block;
  transform: scaleX(-1);
  font-size: 12px;
}

/* 元信息（位置、系统、浏览器）— 与昵称同行 */
.c-meta-item {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  font-size: 12px;
  color: var(--blog-text3);
}
.c-meta-icon {
  width: 13px;
  height: 13px;
  flex-shrink: 0;
}

.c-body {
  font-size: 14px;
  color: var(--blog-text);
  line-height: 1.65;
}
.c-body :deep(p) {
  margin: 4px 0;
}
.c-body :deep(pre) {
  background: #282c34;
  color: #abb2bf;
  padding: 12px 16px;
  border-radius: 6px;
  overflow-x: auto;
  -webkit-overflow-scrolling: touch;
  margin: 8px 0;
  font-size: 13px;
  line-height: 1.5;
}
.c-body :deep(pre code) {
  background: none;
  padding: 0;
  color: inherit;
  font-size: inherit;
}
.c-body :deep(code) {
  background: var(--blog-hover);
  padding: 2px 5px;
  border-radius: 3px;
  font-size: 13px;
  color: var(--blog-text2);
}
.c-body :deep(blockquote) {
  margin: 8px 0;
  padding: 6px 12px;
  border-left: 3px solid var(--blog-border);
  background: var(--blog-hover);
  color: var(--blog-text2);
}
.c-body :deep(ul),
.c-body :deep(ol) {
  padding-left: 20px;
  margin: 4px 0;
}
.c-body :deep(a) {
  color: var(--blog-accent);
  text-decoration: none;
}
.c-body :deep(a:hover) {
  text-decoration: underline;
}
.c-body :deep(h1),
.c-body :deep(h2),
.c-body :deep(h3),
.c-body :deep(h4) {
  margin: 8px 0 4px;
  font-weight: 600;
  color: var(--blog-text);
}
.c-body :deep(h1) {
  font-size: 18px;
}
.c-body :deep(h2) {
  font-size: 16px;
}
.c-body :deep(h3) {
  font-size: 15px;
}
.c-body :deep(img) {
  max-width: 100%;
  border-radius: 4px;
}

.c-date {
  font-size: 12px;
  color: var(--blog-text3);
  margin-left: auto;
  flex-shrink: 0;
}
/* 底部：hover操作在右下角 */
.c-footer {
  display: flex;
  justify-content: flex-end;
  margin-top: 4px;
}
.c-actions {
  display: flex;
  gap: 10px;
  opacity: 0;
  transition: opacity 0.15s;
}
.comment-item:hover .c-actions {
  opacity: 1;
}
.c-actions a {
  font-size: 12px;
  color: var(--blog-text3);
  cursor: pointer;
  text-decoration: none;
}
.c-actions a:hover {
  color: var(--blog-text);
}
.c-actions a.danger:hover {
  color: var(--blog-error-text);
}
.c-edit-wrap {
  display: flex;
  gap: 6px;
  align-items: center;
  margin: 4px 0;
}
.inline-btn {
  background: none;
  border: 1px solid var(--blog-border);
  padding: 3px 10px;
  font-size: 12px;
  cursor: pointer;
  border-radius: 4px;
  font-family: inherit;
}
.inline-btn:hover {
  border-color: var(--blog-text);
}
.empty-comment {
  padding: 32px 0;
  text-align: center;
  color: var(--blog-text3);
  font-size: 14px;
}
@media (max-width: 960px) {
  .article-layout {
    grid-template-columns: minmax(0, 1fr);
    max-width: 784px;
    gap: 16px;
  }
  .article-main,
  .article-sidebar {
    grid-column: 1;
    grid-row: auto;
  }
  .article-sidebar {
    position: static;
  }
}
@media (max-width: 600px) {
  .article-card,
  .related-card,
  .comment-card {
    padding: 16px;
  }
  .article-nav {
    flex-direction: column;
  }
  .form-row {
    flex-direction: column;
    align-items: stretch;
  }
}
</style>
