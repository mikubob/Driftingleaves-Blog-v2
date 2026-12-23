<script setup>
/**
 * Markdown 预览组件 - 渲染文章编辑区的 Markdown 正文、排版主题切换与折叠目录
 * 复用统一渲染组合式函数完成 HTML 安全净化与后台私密文章图片鉴权替换，并同步跟随全局明暗主题。
 */
import { isDark } from '@/utils/theme.js'
import { computed } from 'vue'
import { MdPreview, MdCatalog } from 'md-editor-v3'
import { getImage } from '@/utils/request.js'
import { adminArticleUrl } from '@/utils/markdown.js'
import { previewThemes, useMarkdownPreferences, useMarkdownRendering } from '@/composables/useMarkdownPreview.js'

// 组件入参：markdown 为待预览的 Markdown 原文字符串
const props = defineProps({ markdown: { type: String, default: '' } })

// 作者端排版主题偏好及 Markdown 净化/标题锚点/私密图片渲染控制器
const previewTheme = useMarkdownPreferences('author')
const source = computed(() => props.markdown)
const { renderer, error, sanitize, headingId, onRendered } = useMarkdownRendering(source, adminArticleUrl, getImage)
</script>

<template>
  <div class="markdown-preview">
    <div class="markdown-preferences">
      <label for="saved-preview-theme">作者排版</label>
      <el-select id="saved-preview-theme" v-model="previewTheme" aria-label="作者排版" size="small">
        <el-option v-for="item in previewThemes" :key="item" :label="item" :value="item" />
      </el-select>
    </div>
    <p v-if="error" role="alert" class="error-text">{{ error }}</p>
    <MdPreview
      ref="renderer"
      id="saved-article-preview"
      :model-value="markdown"
      :preview-theme="previewTheme"
      :theme="isDark ? 'dark' : 'light'"
      :sanitize="sanitize"
      :md-heading-id="headingId"
      no-mermaid
      no-katex
      no-echarts
      @on-html-changed="onRendered"
    />
    <details v-if="markdown">
      <summary>文章目录</summary>
      <MdCatalog editor-id="saved-article-preview" :md-heading-id="headingId" />
    </details>
  </div>
</template>
