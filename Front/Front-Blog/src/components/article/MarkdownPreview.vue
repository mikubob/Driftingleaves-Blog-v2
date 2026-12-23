<script setup>
/**
 * 文章正文 Markdown 预览组件 - 按读者阅读排版偏好渲染文章内容并提供图片放大预览
 * 负责集成 md-editor-v3 预览、主题偏好切换、内容安全清洗以及渲染完成后的锚点回调通知。
 */
import { computed, ref, watch } from 'vue'
import { MdPreview } from 'md-editor-v3'
import { useThemeStore } from '@/stores'
import { previewThemes, useMarkdownPreferences, useMarkdownRendering } from '@/composables/useMarkdownPreview.js'

// 组件入参：文章的 Markdown 源码字符串
const props = defineProps({
  markdown: { type: String, required: true },
})

// 组件事件：正文 DOM 渲染与交互初始化完成后通知父组件恢复锚点定位
const emit = defineEmits(['rendered'])

// 主题与阅读排版偏好状态
const themeStore = useThemeStore()
const previewTheme = useMarkdownPreferences()
const themeLabels = {
  default: 'Default',
  github: 'GitHub',
  vuepress: 'VuePress',
  'mk-cute': 'Mk Cute',
  'smart-blue': 'Smart Blue',
  cyanosis: 'Cyanosis',
}

// 正文源码与图片放大弹窗状态
const source = computed(() => props.markdown)
const imageDialog = ref(null)
const previewImage = ref(null)
watch(source, () => imageDialog.value?.close())

// Markdown 渲染实例、HTML 清洗与标题锚点工具
const { renderer, sanitize, headingId, onRendered } = useMarkdownRendering()

/**
 * 正文 HTML 渲染完成后初始化代码块和独立图片预览交互，再通知文章页恢复锚点
 * 保留带外链图片的默认跳转行为，仅为独立图片包裹可键盘聚焦的弹窗触发按钮。
 *
 * @returns {Promise<void>}
 */
async function contentRendered() {
  // 1. 执行通用渲染后置处理（如代码块增强与外链属性补齐）
  await onRendered()
  // 2. 遍历正文中的独立图片，包裹弹窗放大触发按钮并跳过带链接或禁用缩放的图片
  const root = renderer.value?.$el
  for (const image of root?.querySelectorAll('.md-editor-preview img[src]') || []) {
    if (image.closest('a, button') || image.classList.contains('not-zoom')) {
      continue
    }
    const button = document.createElement('button')
    button.type = 'button'
    button.className = 'reader-image-trigger'
    button.setAttribute('aria-haspopup', 'dialog')
    button.setAttribute('aria-label', image.alt ? `放大图片：${image.alt}` : '放大图片')
    button.addEventListener('click', () => {
      previewImage.value = { src: image.currentSrc || image.src, alt: image.alt }
      imageDialog.value.showModal()
    })
    image.replaceWith(button)
    button.append(image)
  }
  // 3. 通知父页面正文交互已就绪
  emit('rendered')
}
</script>

<template>
  <div class="markdown-preview reader-markdown">
    <div class="reader-preferences">
      <label for="reading-theme-select" class="reader-theme-label">
        <svg viewBox="0 0 20 20" width="15" height="15" fill="none" stroke="currentColor" stroke-width="1.4" aria-hidden="true">
          <path d="M3 4h14M3 10h14M3 16h14M7 2v4M13 8v4M8 14v4" />
        </svg>
        阅读主题
      </label>
      <ElSelect id="reading-theme-select" v-model="previewTheme" aria-label="阅读排版" size="small" class="reader-theme-select" :teleported="false">
        <ElOption v-for="item in previewThemes" :key="item" :label="themeLabels[item]" :value="item" />
      </ElSelect>
    </div>
    <MdPreview
      ref="renderer"
      id="public-article-preview"
      :model-value="markdown"
      :preview-theme="previewTheme"
      :theme="themeStore.isDark ? 'dark' : 'light'"
      :sanitize="sanitize"
      :md-heading-id="headingId"
      no-mermaid
      no-katex
      no-echarts
      no-img-zoom-in
      @on-html-changed="contentRendered"
    />
    <dialog
      ref="imageDialog"
      class="reader-image-dialog"
      aria-label="图片预览"
      @click.self="imageDialog.close()"
      @close="previewImage = null"
    >
      <button type="button" aria-label="关闭图片预览" autofocus @click="imageDialog.close()">×</button>
      <img v-if="previewImage" :src="previewImage.src" :alt="previewImage.alt" referrerpolicy="strict-origin-when-cross-origin" />
    </dialog>
  </div>
</template>

<style scoped>
.reader-preferences {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
  padding: 0 0 14px;
  margin-bottom: 8px;
  border-bottom: 1px solid var(--blog-border-light);
  color: var(--blog-text2);
  font: 12px/1.5 var(--blog-sans);
}

.reader-theme-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.reader-theme-select {
  width: 138px;
  --el-border-radius-base: 8px;
  --el-fill-color-blank: var(--blog-hover);
  --el-border-color: var(--blog-border-light);
  --el-text-color-regular: var(--blog-text2);
}

html.dark .reader-theme-select {
  --el-border-color: var(--blog-control-border);
}

.reader-theme-select :deep(.el-select__wrapper) {
  min-height: 30px;
  box-shadow: 0 0 0 1px var(--el-border-color) inset;
}

.reader-theme-select :deep(.el-select__wrapper.is-focused) {
  box-shadow: 0 0 0 1px var(--blog-text) inset;
}

/* 正文融入文章卡片，六种主题只改变排版和强调样式。 */
.reader-markdown :deep(.md-editor) {
  background: transparent;
  border: 0;
  --md-color: var(--blog-text);
  --md-bk-color: transparent;
}

.reader-markdown :deep(:where(div.md-editor-preview)) {
  --md-theme-color: var(--blog-text);
  --md-theme-bg-color: var(--blog-card);
  --md-theme-bg-color-inset: var(--blog-hover);
  --md-theme-border-color: var(--blog-border);
  --md-theme-link-color: var(--blog-accent);
  color: var(--blog-text);
}

.reader-markdown :deep(div.md-editor-preview) {
  font-size: 16px;
  line-height: 1.8;
}

.reader-markdown :deep(.md-editor-dark div.mk-cute-theme) {
  background-image:
    linear-gradient(rgba(255, 255, 255, 0.04) 1px, transparent 1px),
    linear-gradient(90deg, rgba(255, 255, 255, 0.04) 1px, transparent 1px);
}

.reader-markdown :deep(th),
.reader-markdown :deep(td) {
  min-width: 6em;
  overflow-wrap: normal;
}

/* 图片外层由 Markdown 生成，使用正文宽度，避免无尺寸 SVG 的容器缩成零宽。 */
.reader-markdown :deep(figure:has(> .reader-image-trigger)) {
  display: flex;
  width: 100%;
}

.reader-markdown :deep(.reader-image-trigger) {
  display: block;
  max-width: 100%;
  padding: 0;
  border: 0;
  background: transparent;
  cursor: zoom-in;
}

.reader-markdown :deep(.reader-image-trigger img) {
  display: block;
}

.reader-image-dialog {
  width: 100%;
  height: 100dvh;
  max-width: none;
  max-height: none;
  margin: 0;
  padding: 16px;
  border: 0;
  background: transparent;
}

.reader-image-dialog[open] {
  display: grid;
  grid-template: minmax(0, 1fr) / minmax(0, 1fr);
  place-items: center;
}

.reader-image-dialog::backdrop {
  background: rgba(0, 0, 0, 0.8);
}

.reader-image-dialog img {
  display: block;
  max-block-size: 100%;
  object-fit: contain;
  border-radius: 16px;
}

.reader-image-dialog button {
  position: absolute;
  top: 16px;
  right: 16px;
  width: 44px;
  height: 44px;
  border: 1px solid var(--blog-border);
  border-radius: 12px;
  background: var(--blog-card);
  color: var(--blog-text);
  font: 24px/1 var(--blog-sans);
  cursor: pointer;
}

:global(html:has(.reader-image-dialog[open])) {
  overflow-y: hidden;
  scrollbar-gutter: stable;
}
</style>
