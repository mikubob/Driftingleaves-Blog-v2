<script setup>
/**
 * 文章编辑页面 - 提供后台文章的新建、草稿编辑、Markdown 排版预览、附件上传与发布界面
 * 支持文章标题/别名/摘要/分类/标签/封面及可见性配置、快捷键保存、离页未保存拦截与按权限控制编辑和发布能力。
 */
import { useFormError, nullable } from '@/utils/form.js'
import { useLatestRequest } from '@/composables/useList.js'
import * as articleApi from '@/api/article.js'
import * as categoryApi from '@/api/category.js'
import * as tagApi from '@/api/tag.js'
import * as fileApi from '@/api/file.js'
import { isDark } from '@/utils/theme.js'
import { computed, defineAsyncComponent, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute, useRouter } from 'vue-router'
import { Picture } from '@element-plus/icons-vue'
import { MdEditor } from 'md-editor-v3'
import 'md-editor-v3/lib/style.css'
import { getImage, isId } from '@/utils/request.js'
import { can } from '@/stores/session.js'
import { adminArticleUrl, editorImageUrl } from '@/utils/markdown.js'
import { previewThemes, useMarkdownPreferences, useMarkdownRendering } from '@/composables/useMarkdownPreview.js'
import RequestError from '@/components/common/RequestError.vue'
import EmojiPicker from '@/components/form/EmojiPicker.vue'
import ImageUploadField from '@/components/form/ImageUploadField.vue'
import FileUploadProgress from '@/components/form/FileUploadProgress.vue'

// 表单错误提示、异步预览组件及 UTF-8 字节编码器
const { formError, reportFormError } = useFormError()
const MarkdownPreview = defineAsyncComponent(() => import('@/components/media/MarkdownPreview.vue'))
const textEncoder = new TextEncoder()

/**
 * 生成文章表单字段快照
 * 用于脏检查与提交负载构造，避免每次输入都序列化整篇正文。
 *
 * @param {Object} source 文章表单对象
 * @returns {Object} 包含全部可编辑字段的浅拷贝快照
 */
function createFormSnapshot(source) {
  return {
    title: source.title,
    slug: source.slug,
    summary: source.summary,
    categoryId: source.categoryId,
    coverUrl: source.coverUrl,
    articleType: source.articleType,
    originalUrl: source.originalUrl,
    visibility: source.visibility,
    isTop: source.isTop,
    allowComment: source.allowComment,
    markdownContent: source.markdownContent,
    tagIds: [...source.tagIds],
  }
}

/**
 * 逐字段比对当前表单与已保存快照是否一致
 * 用于实时判断当前页面是否存在未保存修改。
 *
 * @param {Object} current 当前表单状态
 * @param {Object} snapshot 最近一次保存的表单快照
 * @returns {boolean} 所有可编辑字段及标签顺序完全一致时返回 true
 */
function isSameForm(current, snapshot) {
  return (
    current.title === snapshot.title &&
    current.slug === snapshot.slug &&
    current.summary === snapshot.summary &&
    current.categoryId === snapshot.categoryId &&
    current.coverUrl === snapshot.coverUrl &&
    current.articleType === snapshot.articleType &&
    current.originalUrl === snapshot.originalUrl &&
    current.visibility === snapshot.visibility &&
    current.isTop === snapshot.isTop &&
    current.allowComment === snapshot.allowComment &&
    current.markdownContent === snapshot.markdownContent &&
    current.tagIds.length === snapshot.tagIds.length &&
    current.tagIds.every((tagId, index) => tagId === snapshot.tagIds[index])
  )
}

// 路由参数、文章标识、请求加载、上传进度与弹窗状态
const route = useRoute()
const router = useRouter()
const id = ref(route.params.id || '')
const status = ref(0)
const { run, loading, error } = useLatestRequest()
loading.value = true
const saving = ref(false)
const uploading = ref('')
const uploadLabel = ref('')
const uploadPercentage = ref(null)
const categories = ref([])
const tags = ref([])
const preview = ref('')
const previewVisible = ref(false)

// 文章表单默认值与响应式表单状态
const initialForm = {
  title: '',
  slug: '',
  summary: '',
  categoryId: null,
  coverUrl: '',
  articleType: 1,
  originalUrl: '',
  visibility: 1,
  isTop: 0,
  allowComment: 1,
  markdownContent: '',
  tagIds: [],
}
const form = reactive({ ...initialForm, tagIds: [] })

// Markdown 作者预览主题及站内附件图片鉴权渲染配置
const previewTheme = useMarkdownPreferences('author')
const { renderer: mdEditor, error: imageError, sanitize, headingId, onRendered } = useMarkdownRendering(
  computed(() => form.markdownContent),
  adminArticleUrl,
  (url, signal) => getImage(editorImageUrl(url, id.value), signal),
  id,
)
watch(imageError, (message) => {
  if (message) {
    ElMessage.error(message)
  }
})

// 脏检查快照、正文 UTF-8 字节计数与当前账号编辑权限判定
const saved = ref(createFormSnapshot(form))
const dirty = computed(() => !isSameForm(form, saved.value))
const markdownBytes = computed(() => textEncoder.encode(form.markdownContent).length)
const editable = computed(() => {
  if (loading.value || error.value) {
    return false
  }
  if (!id.value) {
    return can('blog:article:create')
  }
  return can('blog:article:update') && (status.value !== 1 || can('blog:article:publish'))
})

/**
 * 同步文章标识、发布状态与已保存预览正文
 *
 * @param {Object} result 文章接口响应对象
 * @returns {void}
 */
function applyArticleState(result) {
  id.value = result.data.articleId
  status.value = result.data.status
  preview.value = result.data.markdownContent
}

/**
 * 将文章详情数据回填至编辑表单并重置脏检查快照
 *
 * @param {Object} result 文章详情接口响应对象
 * @returns {void}
 */
function applyDetail(result) {
  const data = result.data
  applyArticleState(result)
  Object.assign(form, {
    title: data.title,
    slug: data.slug,
    summary: data.summary,
    categoryId: data.categoryId,
    coverUrl: data.coverUrl || '',
    articleType: data.articleType,
    originalUrl: data.originalUrl || '',
    visibility: data.visibility,
    isTop: data.isTop,
    allowComment: data.allowComment,
    markdownContent: data.markdownContent,
    tagIds: [...data.tagIds],
  })
  saved.value = createFormSnapshot(form)
}

/**
 * 加载分类/标签字典选项以及已有文章详情
 * 校验路由中的文章 ID 格式，并按权限并发查询分类和标签下拉数据。
 *
 * @returns {Promise<void>} 加载请求 Promise
 */
function load() {
  formError.value = ''
  const articleId = id.value
  return run(
    async (signal) => {
      // 1. 校验编辑模式下的文章 ID 格式是否合法
      if (articleId && !isId(articleId)) {
        throw new Error('文章 ID 格式不正确，请从文章列表重新进入。')
      }
      // 2. 按权限并发查询文章详情与分类、标签选项，确保同一次加载一起生效
      return Promise.all([
        articleId ? articleApi.getDetail(articleId, signal) : null,
        can('blog:category:query') ? categoryApi.getOptionsList(signal) : [],
        can('blog:tag:query') ? tagApi.getOptionsList(signal) : []
      ])
    },
    ([article, categoryOptions, tagOptions]) => {
      // 3. 回填已有文章详情及下拉选项列表
      if (article) {
        applyDetail(article)
      }
      categories.value = categoryOptions
      tags.value = tagOptions
    }
  )
}

/**
 * 保存文章内容并在需要时执行发布
 * 提交前校验必填项、URL 标识格式和正文大小；发布成功且无新输入时返回列表，保存草稿时同步路由 ID。
 *
 * @param {boolean} [publish=false] 保存后是否立即发布文章
 * @param {Object} [options] 导航控制选项
 * @param {boolean} [options.navigate=true] 操作完成后是否自动更新路由或返回列表
 * @returns {Promise<boolean>} 保存/发布成功且期间未产生新未保存修改时返回 true
 */
async function save(publish = false, { navigate = true } = {}) {
  // 1. 校验当前编辑权限、并发互斥状态以及表单业务规则
  if (saving.value || uploading.value || !editable.value) {
    return false
  }
  formError.value = ''
  if (!form.title.trim()) {
    formError.value = '请输入文章标题。'
    return false
  }
  if (!/^[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*$/.test(form.slug)) {
    formError.value = '请输入有效的 URL 标识（字母、数字及单个连字符）。'
    return false
  }
  if (publish && !form.markdownContent.trim()) {
    formError.value = '发布前请输入文章正文。'
    return false
  }
  if (markdownBytes.value > 1048576) {
    formError.value = 'Markdown 正文不能超过 1 MiB。'
    return false
  }
  if (form.articleType !== 1 && !form.originalUrl.trim()) {
    formError.value = '转载或翻译文章必须填写原文地址。'
    return false
  }

  // 2. 生成提交快照并保存正文，避免覆盖请求期间继续输入的新内容
  const snapshot = createFormSnapshot(form)
  const body = {
    ...snapshot,
    tagIds: [...snapshot.tagIds],
    coverUrl: nullable(snapshot.coverUrl),
    originalUrl: nullable(snapshot.originalUrl),
  }
  saving.value = true
  try {
    const result = await articleApi.save(id.value, body)
    applyArticleState(result)
    saved.value = snapshot

    // 3. 如需发布则调用状态更新接口，失败时保留已保存草稿与 ID 防止重复创建
    if (publish) {
      await articleApi.updateStatus({ ids: [id.value], status: 1 })
      status.value = 1
    }
    ElMessage.success(publish ? '文章已保存并发布' : '文章已保存')
  } catch (failure) {
    reportFormError(failure)
    return false
  } finally {
    saving.value = false
  }

  // 4. 全部写入完成后再处理页面跳转或 URL 同步，避免中途卸载编辑器组件
  if (navigate && !dirty.value) {
    if (publish) {
      await returnToArticleList()
    } else if (route.params.id !== id.value) {
      await router.replace({ name: 'article-editor', params: { id: id.value } })
    }
  }
  return !dirty.value
}

/**
 * 返回文章列表页
 * 若上一条历史记录即为文章列表则直接回退，直接打开编辑页时替换为列表路由。
 *
 * @returns {Promise|void} 替换路由时返回跳转结果，回退时无返回值
 */
function returnToArticleList() {
  const listRoute = { name: route.meta.articleListRoute }
  const previousPath = router.options.history.state.back
  if (typeof previousPath === 'string' && router.resolve(previousPath).name === listRoute.name) {
    router.back()
    return
  }
  return router.replace(listRoute)
}

/**
 * 上传文章封面图或正文图片附件
 * 上传前要求文章已保存草稿以获得文章 ID，并校验图片格式和 10 MiB 大小限制。
 *
 * @param {File[]} files 选择上传的图片文件列表
 * @param {Function} callback Markdown 编辑器用于插入图片链接的回调函数
 * @param {boolean} [cover=false] 是否作为文章封面上传
 * @returns {Promise<void>} 上传完成后的 Promise
 */
async function uploadImages(files, callback, cover = false) {
  // 1. 校验编辑权限、草稿保存状态以及图片类型与体积
  if (!editable.value || saving.value || uploading.value) {
    return
  }
  if (!id.value) {
    ElMessage.warning('请先保存草稿，再上传图片。')
    return
  }
  for (const file of files) {
    if (!['image/png', 'image/jpeg', 'image/webp'].includes(file.type) || file.size === 0 || file.size > 10485760) {
      ElMessage.error('请选择不超过 10 MiB 的 PNG/JPEG/WebP 图片。')
      return
    }
  }
  uploading.value = cover ? 'cover' : 'body'
  try {
    // 2. 按顺序逐个上传附件并记录返回的直链或站内访问地址
    const urls = []
    for (const [index, file] of files.entries()) {
      uploadLabel.value = files.length > 1 ? `正文图片 ${index + 1}/${files.length}` : '正文图片'
      uploadPercentage.value = null
      const body = new FormData()
      body.append('file', file)
      body.append('usage', cover ? 'ARTICLE_COVER' : 'ARTICLE_IMAGE')
      const { data } = await fileApi.uploadAttachment(body, (percentage) => {
        uploadPercentage.value = percentage
      })
      // 启用 CDN 时直接使用后端返回的直链，未启用时回退站内附件路径
      urls.push(data.url || fileApi.publicContentUrl(data.fileId, id.value))
    }
    // 3. 封面图回填至表单字段，正文图片交由编辑器插入光标位置
    if (cover) {
      form.coverUrl = urls[0]
    } else {
      callback(urls)
    }
    ElMessage.success('图片已插入，请保存文章')
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    uploadPercentage.value = null
    uploading.value = ''
  }
}

/**
 * 切换文章类型时联动清理原文地址
 * 切回原创类型（1）时清空不再需要提交的原文链接。
 *
 * @param {number} value 选中的文章类型值
 * @returns {void}
 */
function changeArticleType(value) {
  if (value === 1) {
    form.originalUrl = ''
  }
}

/**
 * 标题失焦时自动生成 URL 标识（slug）
 * 仅在当前未手动填写别名且标题非空时生效，无法提取英文字符时回退时间戳别名。
 *
 * @returns {void}
 */
function autoSlug() {
  if (!form.slug && form.title.trim()) {
    form.slug = form.title.toLowerCase()
      .replace(/[^a-z0-9]+/g, '-')
      .replace(/^-|-$/g, '')
      .slice(0, 50)
      .replace(/-$/, '') || `article-${Date.now()}`
  }
}

/**
 * 在 Markdown 编辑器当前光标处插入表情字符
 *
 * @param {string} char 选中的表情字符
 * @returns {void}
 */
function insertEmoji(char) {
  mdEditor.value?.insert(() => ({ targetValue: char }))
}

/**
 * 处理编辑器全局快捷键
 * 拦截 Ctrl+S / Cmd+S 并触发草稿保存。
 *
 * @param {KeyboardEvent} event 键盘按下事件
 * @returns {void}
 */
function onKeydown(event) {
  if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 's') {
    event.preventDefault()
    save(false)
  }
}

/**
 * 离页前确认未保存修改的处理方式
 * 存在保存/上传中任务时阻止离开；存在未保存内容时询问保存并离开、放弃修改或留在当前页。
 *
 * @returns {Promise<boolean>} 允许离开或切换文章时返回 true
 */
async function discard() {
  if (saving.value || uploading.value) {
    ElMessage.warning('请等待保存或上传完成。')
    return false
  }
  if (!dirty.value) {
    return true
  }
  try {
    // 1. 弹出离页确认框，区分保存并离开、放弃修改与关闭弹窗
    await ElMessageBox.confirm('你有未保存的内容，是否保存后离开？', '未保存的修改', {
      confirmButtonText: '保存并离开',
      cancelButtonText: '不保存',
      distinguishCancelAndClose: true,
    })
    // 2. 选择保存时由路由守卫接管后续导航，避免保存函数重复替换路由
    return await save(false, { navigate: false })
  } catch (action) {
    return action === 'cancel'
  }
}

/**
 * 浏览器标签页关闭或刷新前提示未保存的修改
 *
 * @param {BeforeUnloadEvent} event 浏览器卸载前事件
 * @returns {void}
 */
function beforeUnload(event) {
  if (dirty.value || saving.value || uploading.value) {
    event.preventDefault()
    event.returnValue = ''
  }
}

// 路由离开与切换文章守卫：创建草稿仅同步 URL，切换至其他文章时先确认未保存修改再重置表单
onBeforeRouteLeave(discard)
onBeforeRouteUpdate(async (to) => {
  const nextId = to.params.id || ''
  if (nextId === id.value) {
    return true
  }
  if (!(await discard())) {
    return false
  }
  id.value = nextId
  status.value = 0
  Object.assign(form, initialForm, { tagIds: [] })
  saved.value = createFormSnapshot(form)
  await load()
  return true
})

// 挂载时加载数据并注册快捷键与离页提示监听，卸载时统一清理
onMounted(() => {
  load()
  window.addEventListener('beforeunload', beforeUnload)
  window.addEventListener('keydown', onKeydown)
})
onBeforeUnmount(() => {
  window.removeEventListener('beforeunload', beforeUnload)
  window.removeEventListener('keydown', onKeydown)
})
</script>

<template>
  <section v-loading="loading" class="article-edit">
    <div class="edit-topbar">
      <h1 class="edit-title">{{ id ? '编辑文章' : '新建文章' }}</h1>
      <div class="edit-actions">
        <span class="save-state">{{ dirty ? '有未保存的修改' : '内容已同步' }}</span>
        <el-button size="small" @click="returnToArticleList">返回列表</el-button>
        <el-button v-if="id" size="small" @click="previewVisible = true">已保存内容预览</el-button>
        <el-button
          size="small"
          type="primary"
          :disabled="!editable || !!uploading"
          :loading="saving"
          @click="save(false)"
        >
          保存文章
        </el-button>
        <el-button
          v-if="can('blog:article:publish')"
          size="small"
          type="success"
          :disabled="!editable || !!uploading"
          :loading="saving"
          @click="save(true)"
        >
          发布
        </el-button>
      </div>
    </div>
    <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
    <RequestError :message="error" @retry="load" />
    <el-alert
      v-if="!editable && !loading && !error"
      title="当前账号缺少编辑权限；编辑已发布文章还需发布权限。"
      type="warning"
      :closable="false"
    />
    <div class="title-row">
      <el-input
        v-model="form.title"
        aria-label="文章标题"
        placeholder="请输入文章标题…"
        class="title-input"
        size="large"
        maxlength="200"
        :disabled="!editable"
        @blur="autoSlug"
      />
    </div>
    <div v-if="!error" class="edit-body">
      <div class="editor-panel">
        <div class="markdown-preferences">
          <label for="editor-preview-theme">作者排版</label>
          <el-select id="editor-preview-theme" v-model="previewTheme" aria-label="作者排版" size="small">
            <el-option v-for="item in previewThemes" :key="item" :label="item" :value="item" />
          </el-select>
        </div>
        <FileUploadProgress
          v-if="uploading === 'body'"
          class="editor-upload-progress"
          :label="uploadLabel"
          :percentage="uploadPercentage"
        />
        <MdEditor
          ref="mdEditor"
          v-model="form.markdownContent"
          :preview-theme="previewTheme"
          :theme="isDark ? 'dark' : 'light'"
          :md-heading-id="headingId"
          :toolbars-exclude="['mermaid', 'katex', 'github', 'save']"
          :sanitize="sanitize"
          :disabled="!editable"
          no-mermaid
          no-katex
          no-echarts
          class="md-editor-fill"
          @on-html-changed="onRendered"
          @on-upload-img="uploadImages"
        />
        <div v-if="editable" class="editor-toolbar-emoji">
          <EmojiPicker @select="insertEmoji" />
        </div>
        <p class="editor-hint">
          {{ markdownBytes.toLocaleString() }} / 1,048,576 字节
          <template v-if="!id"> · 保存草稿后可上传图片</template>
        </p>
      </div>
      <aside class="edit-aside">
        <div class="aside-mobile-head">
          <span class="aside-mobile-title">发布设置</span>
        </div>
        <div class="edit-form">
          <label>
            URL 标识（唯一）
            <el-input
              v-model="form.slug"
              aria-label="URL 标识"
              maxlength="200"
              :disabled="!editable"
              placeholder="例如 a-new-beginning"
            />
          </label>
          <label>
            摘要
            <el-input
              v-model="form.summary"
              type="textarea"
              :rows="4"
              maxlength="500"
              :disabled="!editable"
            />
          </label>
          <label>
            分类
            <el-select
              v-model="form.categoryId"
              :disabled="!editable || !can('blog:category:query')"
              clearable
              filterable
              placeholder="未分类"
              @clear="form.categoryId = null"
            >
              <el-option
                v-for="item in categories"
                :key="item.categoryId"
                :value="item.categoryId"
                :label="item.categoryName"
              />
            </el-select>
          </label>
          <label>
            标签
            <el-select
              v-model="form.tagIds"
              multiple
              :multiple-limit="20"
              filterable
              :disabled="!editable || !can('blog:tag:query')"
            >
              <el-option
                v-for="item in tags"
                :key="item.tagId"
                :value="item.tagId"
                :label="item.tagName"
              />
            </el-select>
          </label>
          <ImageUploadField
            v-model="form.coverUrl"
            label="封面地址"
            type="text"
            :fallback-icon="Picture"
            :preview-src="editorImageUrl(form.coverUrl.trim(), id)"
            :disabled="!editable"
            :upload-disabled="saving || !!uploading"
            :uploading="uploading === 'cover'"
            :percentage="uploadPercentage"
            can-upload
            @select="uploadImages([$event], null, true)"
          />
          <label>
            文章类型
            <el-radio-group
              v-model="form.articleType"
              :disabled="!editable"
              @change="changeArticleType"
            >
              <el-radio :value="1">原创</el-radio>
              <el-radio :value="2">转载</el-radio>
              <el-radio :value="3">翻译</el-radio>
            </el-radio-group>
          </label>
          <label v-if="form.articleType !== 1">
            原文地址
            <el-input
              v-model="form.originalUrl"
              type="url"
              required
              maxlength="2048"
              :disabled="!editable"
            />
          </label>
          <div class="switch-row">
            <span>公开文章</span>
            <el-switch
              v-model="form.visibility"
              :active-value="1"
              :inactive-value="2"
              :disabled="!editable"
            />
          </div>
          <div class="switch-row">
            <span>置顶文章</span>
            <el-switch
              v-model="form.isTop"
              :active-value="1"
              :inactive-value="0"
              :disabled="!editable"
            />
          </div>
          <div class="switch-row">
            <span>允许评论</span>
            <el-switch
              v-model="form.allowComment"
              :active-value="1"
              :inactive-value="0"
              :disabled="!editable"
            />
          </div>
        </div>
      </aside>
    </div>
    <el-dialog v-model="previewVisible" title="已保存内容预览" width="850px" destroy-on-close>
      <p v-if="dirty" class="muted-text">当前修改尚未保存，以下为上次保存时的正文。</p>
      <MarkdownPreview :markdown="preview" />
    </el-dialog>
  </section>
</template>
<style scoped>
.article-edit {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  background: var(--admin-hover);
}

/* 文章编辑器顶部的标题和操作区。 */
.edit-topbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-shrink: 0;
  gap: 12px;
  padding: 8px 16px;
  border-bottom: 1px solid var(--admin-border);
  background: var(--admin-card);
}

.edit-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--admin-text-1);
}

.edit-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.save-state,
.editor-hint {
  color: var(--admin-text-3);
  font-size: 12px;
}

.editor-hint {
  padding: 8px 12px;
  background: var(--admin-card);
}

.title-row {
  flex-shrink: 0;
  padding: 12px 16px;
  border-bottom: 1px solid var(--admin-border);
  background: var(--admin-card);
}

.title-input :deep(.el-input__inner) {
  font-size: 20px;
  font-weight: 600;
}

/* 编辑器填满剩余空间，设置侧栏独立滚动。 */
.edit-body {
  display: flex;
  flex: 1;
  min-height: 0;
  overflow: hidden;
}

.editor-panel {
  position: relative;
  display: flex;
  flex-direction: column;
  flex: 1;
  min-width: 0;
  overflow: hidden;
}

.md-editor-fill {
  flex: 1;
  min-height: 0;
  height: 100%;
}

.editor-panel :deep(.md-editor) {
  border: none;
  border-radius: 0;
}

.editor-panel :deep(.md-editor-toolbar-wrapper) {
  border-bottom: 1px solid var(--admin-border);
  background: var(--admin-hover);
}

.editor-upload-progress {
  padding: 8px 12px;
  background: var(--el-bg-color);
}

.editor-panel:has(:deep(.md-editor-fullscreen)) .editor-upload-progress {
  position: fixed;
  inset: auto 16px 36px;
  z-index: 10001;
  width: min(360px, calc(100% - 32px));
  margin-inline: auto;
  border-radius: 8px;
  corner-shape: squircle;
  box-shadow: var(--el-box-shadow-light);
}

/* 代码块头部不能遮挡离页确认弹窗。 */
.editor-panel :deep(.md-editor-code-head) {
  z-index: 1 !important;
}

.editor-toolbar-emoji {
  position: absolute;
  right: 8px;
  bottom: 78px;
  z-index: 20;
}

.editor-toolbar-emoji :deep(.emoji-panel) {
  right: 0;
  left: auto;
  transform: none;
}

.edit-aside {
  width: 230px;
  flex-shrink: 0;
  overflow-y: auto;
  padding: 16px 12px;
  border-left: 1px solid var(--admin-border);
  background: var(--admin-card);
}

.edit-aside .edit-form {
  gap: 16px;
}

.aside-mobile-head {
  display: none;
}

@media (max-width: 1024px) {
  .edit-body {
    flex-direction: column;
    overflow-y: auto;
  }

  .editor-panel {
    flex: 0 0 auto;
    height: 62vh;
    min-height: 460px;
  }

  .edit-aside {
    width: 100%;
    overflow: visible;
    border-top: 1px solid var(--admin-border);
    border-left: none;
  }
}

@media (max-width: 768px) {
  .edit-topbar {
    flex-wrap: wrap;
    padding: 8px 12px;
  }

  .edit-actions {
    width: 100%;
  }

  .edit-actions .el-button {
    margin-left: 0;
  }

  .save-state {
    display: none;
  }

  .title-row {
    padding: 12px 12px;
  }

  .edit-body {
    padding: 12px;
  }

  .editor-panel {
    height: 68vh;
    border: 1px solid var(--admin-border);
    border-radius: 8px;
  }

  .editor-panel :deep(.md-editor-toolbar) {
    min-width: max-content;
  }

  .editor-panel :deep(.md-editor-toolbar-wrapper) {
    overflow-x: auto;
  }

  .edit-aside {
    margin-top: 12px;
    border: 1px solid var(--admin-border);
    border-radius: 8px;
  }

  .aside-mobile-head {
    display: block;
    margin-bottom: 16px;
    font-weight: 600;
  }
}
</style>
