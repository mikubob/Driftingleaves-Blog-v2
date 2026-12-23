<script setup>
/**
 * 留言板
 * 支持发表留言和回复，登录身份变化后重置表单与留言计数。
 */
import { inject, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { postMessage } from '@/api/discussion.js'
import { session, can } from '@/stores/session.js'
import { useDiscussionForm } from '@/composables/useDiscussionForm.js'
import SidebarCard from '@/components/layout/SidebarCard.vue'
import CaptchaField from '@/components/auth/CaptchaField.vue'
import DiscussionList from '@/components/discussion/DiscussionList.vue'
import EmojiPicker from '@/components/discussion/EmojiPicker.vue'
import DrawnCheckbox from '@/components/common/DrawnCheckbox.vue'
const route = useRoute()
const { articleTitle, articleMeta } = inject('setHero')
articleTitle.value = '留言板'
articleMeta.value = '说点什么吧'
const captcha = ref(null)
const msgTextareaRef = ref(null)
const { form, errors, contentLength, validateContent, insertEmoji: insertMsgEmoji, resetForm: clearForm } = useDiscussionForm(msgTextareaRef, { isMarkdown: false, isSecret: false, isNotice: false })
const replyTarget = ref(null)
const submitting = ref(false)
const messageTotal = ref(null)
const refresh = ref(0)
function resetForm() {
  clearForm()
  replyTarget.value = null
}
// 登录身份变化时清空原计数和表单输入，等待重新拉取留言列表。
watch(() => session.user?.userId, () => {
  messageTotal.value = null
  resetForm()
}, { flush: 'sync' })
function startReply(item) {
  replyTarget.value = item
  form.value.isSecret = item.isSecret === 1
  msgTextareaRef.value?.focus()
}
/**
 * 提交留言或回复，失败时保留输入。
 * @returns {Promise<void>}
 */
async function handleSubmit() {
  if (submitting.value || !validateContent()) {
    return
  }
  submitting.value = true
  try {
    const body = {
      content: form.value.content.trim(),
      contentFormat: form.value.isMarkdown ? 1 : 0,
      notifyReply: form.value.isNotice ? 1 : 0,
      parentId: replyTarget.value?.id || null,
      isSecret: form.value.isSecret || replyTarget.value?.isSecret === 1 ? 1 : 0,
    }
    const result = await postMessage(body, captcha.value.getValue())
    resetForm()
    refresh.value += 1
    ElMessage.success(result.data.status === 0 ? '留言已提交，正在等待审核' : '留言已发表')
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    captcha.value?.refresh()
    submitting.value = false
  }
}
</script>

<template>
  <div class="message-page">
    <div class="message-layout">
      <div class="message-inner">
        <!-- 留言表单 -->
        <p v-if="!session.user">
          <router-link :to="{ path: '/login', query: { redirect: route.fullPath } }">登录后留言 →</router-link>
        </p>
        <p v-else-if="!can('blog:message:create')">当前账号没有留言权限。</p>
        <fieldset v-else class="msg-form form-card" :disabled="submitting">
          <h3 class="form-title">
            <i class="iconfont icon-liuyan" />
            写留言
          </h3>
          <div v-if="replyTarget" class="reply-tip">
            回复
            <strong>{{ replyTarget.nickname }}</strong>
            <button type="button" class="cancel" aria-label="取消回复" @click="resetForm">&times;</button>
          </div>
          <div class="textarea-wrap">
            <textarea
              ref="msgTextareaRef"
              v-model="form.content"
              aria-label="留言正文"
              :class="[
                'form-textarea',
                { 'form-textarea-error': errors.content }
              ]"
              placeholder="写点什么..."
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
            <DrawnCheckbox
              v-model="form.isSecret"
              :disabled="replyTarget?.isSecret === 1"
              label="悄悄话"
            />
            <DrawnCheckbox v-model="form.isNotice" label="邮件提醒" />
            <DrawnCheckbox v-model="form.isMarkdown" label="Markdown" />
            <div class="form-actions">
              <EmojiPicker @select="insertMsgEmoji">
                <template #trigger>
                  <i class="iconfont icon-talk_emjio" />
                </template>
              </EmojiPicker>
              <button class="btn-submit" :disabled="submitting || !captcha?.ready" @click="handleSubmit">
                留言
              </button>
            </div>
          </div>
        </fieldset>
        <!-- 留言数 -->
        <div v-if="messageTotal !== null" class="msg-count">
          <span>共 {{ messageTotal }} 条主留言</span>
        </div>
        <!-- 留言列表 -->
        <DiscussionList
          :key="refresh"
          kind="messages"
          :allow-reply="!submitting"
          @reply="startReply"
          @total="messageTotal = $event"
        />
      </div>
      <SidebarCard />
    </div>
  </div>
</template>

<style scoped>
.message-page {
  width: 100%;
}
.message-layout {
  display: flex;
  gap: 24px;
  align-items: flex-start;
}
.message-inner {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

/* 表单卡片 */
.form-card {
  background: var(--blog-card);
  border-radius: 8px;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.04);
  border: 1px solid var(--blog-border);
  padding: 20px 24px;
}
.form-title {
  font-size: 16px;
  font-weight: 700;
  margin: 0 0 14px;
  color: var(--blog-text);
  display: flex;
  align-items: center;
  gap: 6px;
}
.form-title .iconfont {
  font-size: 17px;
}
.reply-tip {
  font-size: 13px;
  color: var(--blog-text2);
  margin-bottom: 10px;
  padding: 8px 12px;
  background: var(--blog-hover);
  border-radius: 6px;
  display: flex;
  align-items: center;
  gap: 4px;
}
.cancel {
  border: none;
  background: none;
  padding: 0 2px;
  cursor: pointer;
  font-size: 16px;
  line-height: 1;
  margin-left: auto;
  color: var(--blog-text3);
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
  padding: 9px 12px;
  border: 1px solid var(--blog-control-border);
  border-radius: 6px;
  font-size: 13px;
  outline: none;
  background: var(--blog-card);
  font-family: inherit;
  box-sizing: border-box;
}
.form-input:focus {
  border-color: var(--blog-text);
}
.textarea-wrap {
  margin-bottom: 8px;
}
.form-textarea {
  width: 100%;
  padding: 10px 12px;
  border: 1px solid var(--blog-control-border);
  border-radius: 6px;
  font-size: 13px;
  outline: none;
  resize: vertical;
  font-family: inherit;
  background: var(--blog-card);
  box-sizing: border-box;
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
.form-input-error,
.form-input-error:focus {
  border-color: var(--blog-error-text);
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
.btn-submit {
  padding: 8px 24px;
  font-size: 13px;
  border: none;
  background: var(--el-color-primary);
  color: var(--blog-primary-ink);
  border-radius: 6px;
  cursor: pointer;
  font-family: inherit;
  margin-left: auto;
  transition: background 0.15s;
}
.btn-submit:hover:not(:disabled) {
  background: var(--el-color-primary-light-3);
}
.btn-submit:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
html.dark .btn-submit:disabled {
  opacity: 1;
  color: var(--blog-disabled-text);
  background: var(--blog-disabled-bg);
}

/* 留言数 */
.msg-count {
  font-size: 13px;
  color: var(--blog-text3);
  padding: 0 4px;
}

/* 留言卡片 */
.msg-item-card {
  display: flex;
  gap: 12px;
  background: var(--blog-card);
  border-radius: 8px;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.04);
  border: 1px solid var(--blog-border);
  padding: 18px 22px;
  margin-bottom: 12px;
}

/* 头像 */
.msg-avatar {
  flex-shrink: 0;
  width: 40px;
  height: 40px;
}
.msg-avatar-sm {
  width: 32px;
  height: 32px;
}
.msg-avatar-img {
  width: 100%;
  height: 100%;
  border-radius: 50%;
  object-fit: cover;
  border: 2px solid var(--blog-border);
}
.msg-avatar-letter {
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
.msg-avatar-sm .msg-avatar-letter {
  font-size: 13px;
}

.msg-main {
  flex: 1;
  min-width: 0;
}
.msg-head {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.msg-nick {
  font-size: 14px;
  font-weight: 700;
  color: var(--blog-text);
}
.badge-admin {
  font-size: 10px;
  padding: 1px 6px;
  background: var(--el-color-primary);
  color: var(--blog-primary-ink);
  border-radius: 3px;
  font-weight: 600;
}
.reply-to {
  font-size: 12px;
  color: var(--blog-text3);
}
.msg-pending {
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

/* 元信息 — 与昵称同行 */
.msg-meta-item {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  font-size: 12px;
  color: var(--blog-text3);
}
.msg-meta-icon {
  width: 13px;
  height: 13px;
  flex-shrink: 0;
}
.msg-date {
  font-size: 12px;
  color: var(--blog-text3);
  margin-left: auto;
  flex-shrink: 0;
}

.msg-body {
  font-size: 14px;
  color: var(--blog-text);
  line-height: 1.7;
}
.msg-body :deep(p) {
  margin: 4px 0;
}
.msg-body :deep(pre) {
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
.msg-body :deep(pre code) {
  background: none;
  padding: 0;
  color: inherit;
  font-size: inherit;
}
.msg-body :deep(code) {
  background: var(--blog-hover);
  padding: 2px 5px;
  border-radius: 3px;
  font-size: 13px;
  color: var(--blog-text2);
}
.msg-body :deep(blockquote) {
  margin: 8px 0;
  padding: 6px 12px;
  border-left: 3px solid var(--blog-border);
  background: var(--blog-hover);
  color: var(--blog-text2);
}
.msg-body :deep(ul),
.msg-body :deep(ol) {
  padding-left: 20px;
  margin: 4px 0;
}
.msg-body :deep(a) {
  color: var(--blog-accent);
  text-decoration: none;
}
.msg-body :deep(a:hover) {
  text-decoration: underline;
}
.msg-body :deep(h1),
.msg-body :deep(h2),
.msg-body :deep(h3),
.msg-body :deep(h4) {
  margin: 8px 0 4px;
  font-weight: 600;
  color: var(--blog-text);
}
.msg-body :deep(h1) {
  font-size: 18px;
}
.msg-body :deep(h2) {
  font-size: 16px;
}
.msg-body :deep(h3) {
  font-size: 15px;
}
.msg-body :deep(img) {
  max-width: 100%;
  border-radius: 4px;
}

/* 底部：hover操作在右下角 */
.msg-footer {
  display: flex;
  justify-content: flex-end;
  margin-top: 4px;
}
.msg-actions {
  display: flex;
  gap: 12px;
  opacity: 0;
  transition: opacity 0.15s;
}
.msg-item-card:hover .msg-actions,
.msg-child:hover > .msg-main > .msg-footer > .msg-actions {
  opacity: 1;
}
.act {
  font-size: 12px;
  color: var(--blog-text3);
  cursor: pointer;
  transition: color 0.15s;
}
.act:hover {
  color: var(--blog-text);
}
.act.del:hover {
  color: var(--blog-error-text);
}

/* 子留言 */
.msg-children {
  margin-top: 8px;
  padding-left: 4px;
  border-left: 2px solid var(--blog-border);
}
.msg-child {
  display: flex;
  gap: 10px;
  padding: 10px 0;
}
.msg-child + .msg-child {
  border-top: 1px dashed var(--blog-border);
}

.placeholder {
  padding: 20px 0;
}
.sk-line {
  height: 14px;
  background: var(--blog-hover);
  border-radius: 4px;
  margin-bottom: 12px;
  width: 60%;
}
.empty {
  text-align: center;
  color: var(--blog-text3);
  padding: 40px 0;
  font-size: 14px;
}

@media (max-width: 1220px) {
  .message-layout {
    display: grid;
    grid-template-columns: minmax(0, 1fr) minmax(236px, 280px);
    align-items: start;
  }
}

@media (max-width: 960px) {
  .message-layout {
    flex-direction: column;
    display: flex;
  }
  .message-inner {
    width: 100%;
  }
}
@media (max-width: 600px) {
  .form-card,
  .msg-item-card {
    padding: 14px 16px;
  }
  .form-row {
    flex-direction: column;
    align-items: stretch;
  }
  .msg-meta-item {
    display: none;
  }
  .msg-child {
    gap: 8px;
  }
}
</style>
