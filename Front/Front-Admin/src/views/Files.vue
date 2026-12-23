<script setup>
/**
 * 文件管理页面 - 提供后台上传文件的检索、上传、详情预览与清理界面
 * 支持按文件名、上传者 ID 与 MIME 类型筛选，提供带进度条的文件上传、图片/音频/歌词文本预览以及单条和批量删除（受引用保护的文件无法删除）。
 */
import * as fileApi from '@/api/file.js'
import { onBeforeUnmount, onDeactivated, onMounted, ref, computed } from 'vue'
import { getFile } from '@/utils/request.js'
import { can } from '@/stores/session.js'
import { formatCount, formatTime } from '@/utils/format.js'
import { useList } from '@/composables/useList.js'
import ListPager from '@/components/common/ListPager.vue'
import RequestError from '@/components/common/RequestError.vue'
import BatchActions from '@/components/table/BatchActions.vue'
import AdminIcon from '@/components/common/AdminIcon.vue'
import FileUploadProgress from '@/components/form/FileUploadProgress.vue'
import ImagePreview from '@/components/media/ImagePreview.vue'
import AdminBadge from '@/components/common/AdminBadge.vue'

// 存储方式对应的徽标色调映射
const storageTones = { local: 'cyan', oss: 'indigo' }

// 文件分页列表状态
const {
  filters, rows, page, pageSize, total, totalPages, loading, error, load, reset, changePage, changePageSize,
} = useList(
  fileApi.resource,
  { keyword: '', uploaderId: '', mimeType: '' },
)

// 文件上传输入、进度提示与详情/预览弹窗状态
const input = ref(null)
const busy = ref(false)
const uploadName = ref('')
const uploadPercentage = ref(null)
const detailVisible = ref(false)
const detailId = ref('')
const detail = ref(null)
const detailError = ref('')
const previewUrl = ref('')
const previewText = ref('')
const previewLoading = ref(false)
const previewError = ref('')
let controller

// 文件业务用途枚举到中文名称的映射表
const usageLabels = {
  ARTICLE_COVER: '文章封面',
  ARTICLE_IMAGE: '文章配图',
  MUSIC_COVER: '音乐封面',
  AVATAR: '头像',
  LINK_AVATAR: '友链头像',
  EXPERIENCE_LOGO: '经历标志',
  ICON: '图标',
  IMAGE: '其他图片',
  SONG: '歌曲',
  LYRIC: '歌词',
  ATTACHMENT: '附件',
}

/**
 * 将文件用途枚举值格式化为中文标签
 *
 * @param {Object} file 文件记录对象
 * @returns {string} 对应的中文用途名称，未知值返回“用途异常”
 */
function fileUsage(file) {
  const usage = file.usage
  return Object.hasOwn(usageLabels, usage) ? usageLabels[usage] : '用途异常'
}

/**
 * 中止进行中的详情与预览请求并释放图片 Blob 临时地址
 * 防止内存泄漏或旧请求结果污染新打开的详情弹窗。
 *
 * @returns {void}
 */
function releasePreview() {
  controller?.abort()
  previewText.value = ''
  if (previewUrl.value) {
    URL.revokeObjectURL(previewUrl.value)
    previewUrl.value = ''
  }
}

/**
 * 打开文件详情弹窗并依次加载元信息与内容预览
 * 先展示文件元信息，确认未切换文件后再触发预览内容读取。
 *
 * @param {string} fileId 目标文件 ID
 * @returns {Promise<void>} 详情查询完成后的 Promise
 */
async function openDetail(fileId) {
  releasePreview()
  controller = new AbortController()
  const { signal } = controller
  // 1. 重置上次文件详情状态并打开弹窗
  detailId.value = fileId
  detail.value = null
  detailError.value = ''
  detailVisible.value = true

  try {
    // 2. 查询文件详情，若期间切换或关闭弹窗则放弃后续预览加载
    const { data } = await fileApi.getDetail(fileId, signal)
    if (signal.aborted) {
      return
    }
    detail.value = data
    loadPreview()
  } catch (failure) {
    if (!signal.aborted) {
      detailError.value = failure.message
    }
  }
}

/**
 * 加载当前文件的预览内容
 * 音频直接由 audio 标签流式加载；图片生成 ObjectURL，文本歌词按 UTF-8 解码展示；失败时保留已加载的文件元信息。
 *
 * @returns {Promise<void>} 预览内容加载完成后的 Promise
 */
async function loadPreview() {
  const { signal } = controller
  const { mimeType, previewUrl: contentPath } = detail.value
  previewError.value = ''
  // 1. 音频文件由浏览器原生播放器直接按鉴权地址拉流，无需预下载为 Blob
  if (mimeType.startsWith('audio/')) {
    previewLoading.value = false
    return
  }
  previewLoading.value = true
  try {
    // 2. 通过后台授权接口下载文件内容，并按类型转换为图片临时链接或文本
    const file = await getFile(contentPath, signal)
    if (mimeType.startsWith('image/')) {
      if (!signal.aborted) {
        previewUrl.value = URL.createObjectURL(file)
      }
    } else {
      // 3. 异步解码文本歌词内容，请求取消后忽略旧解码结果
      const content = await file.text()
      if (!signal.aborted) {
        previewText.value = content
      }
    }
  } catch (failure) {
    if (!signal.aborted) {
      previewError.value = failure.message
    }
  } finally {
    if (!signal.aborted) {
      previewLoading.value = false
    }
  }
}

/**
 * 处理本地文件选择事件并执行上传
 * 上传过程实时回调传输百分比，完成后清空上传进度并刷新至列表首页。
 *
 * @param {Event} event 文件输入框 change 事件
 * @returns {Promise<void>} 上传流程结束后的 Promise
 */
async function upload(event) {
  // 1. 读取选中的首个文件并立即清空 input 值，允许重复选择同一文件
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file || busy.value) {
    return
  }
  busy.value = true
  uploadName.value = file.name
  try {
    // 2. 上传文件并同步更新进度条，成功后刷新列表第一页
    await fileApi.uploadFile(file, undefined, undefined, (percentage) => {
      uploadPercentage.value = percentage
    })
    ElMessage.success('文件已上传')
    load(true)
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    uploadName.value = ''
    uploadPercentage.value = null
    busy.value = false
  }
}

/**
 * 二次确认后删除单个文件记录
 * 受文章、音乐等站内业务引用的文件会由服务端拒绝并返回具体原因。
 *
 * @param {Object} row 当前文件行记录
 * @returns {Promise<void>} 删除完成后的 Promise
 */
async function remove(row) {
  if (busy.value) {
    return
  }
  busy.value = true
  try {
    // 1. 弹窗确认删除目标及引用保护规则
    await ElMessageBox.confirm(
      `删除文件「${row.originalName}」？仍被站内内容引用的文件无法删除。`,
      '删除文件',
      { confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    busy.value = false
    return
  }
  try {
    // 2. 通过批量删除接口提交单条记录，并校验逐项执行结果
    const { data } = await fileApi.deleteBatch({ ids: [row.fileId] })
    if (data.results[0].code !== 'OK') {
      throw new Error(data.results[0].msg)
    }
    ElMessage.success('文件已删除')
    load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    busy.value = false
  }
}

// 挂载时加载文件列表；卸载或被 KeepAlive 切走时释放预览资源
onMounted(load)
onBeforeUnmount(releasePreview)
onDeactivated(() => {
  detailVisible.value = false
  releasePreview()
})

// 批量操作组件、表格引用及按权限生成的批量删除配置
const batch = ref(null)
const batchTable = ref(null)
const batchActions = computed(() => {
  const actions = []
  if (can('blog:file:delete')) {
    actions.push({
      label: '批量删除',
      path: 'batch-delete',
      fileResults: true,
      danger: true,
      warning: '文件将逐项清理。删除公开图片会使其地址失效；受文章或音乐保护的附件无法删除。',
    })
  }
  return actions
})
</script>

<template>
  <section>
    <div class="page-header">
      <div>
        <h1>文件管理</h1>
      </div>
      <div>
        <input ref="input" type="file" :accept="Object.values(fileApi.fileAccept).join(',')" hidden @change="upload" />
        <el-tooltip
          v-if="can('blog:file:upload')"
          :trigger="['hover', 'focus']"
          content="图片 ≤10 MiB；MP3/WAV/OGG/FLAC/M4A/AAC/Opus ≤128 MiB；UTF-8 LRC/TXT/JSON ≤1 MiB"
          placement="bottom"
        >
          <el-button type="primary" :loading="busy" @click="input.click()">
            <AdminIcon name="plus" />
            上传文件
          </el-button>
        </el-tooltip>
      </div>
    </div>
    <FileUploadProgress
      v-if="uploadName"
      class="files-upload-progress"
      :label="uploadName"
      :percentage="uploadPercentage"
    />
    <el-card class="filter-card" shadow="never">
      <form class="filter-form" @submit.prevent="load(true)">
        <el-input
          v-model="filters.keyword"
          aria-label="原始文件名或存储文件名"
          placeholder="原始文件名 / 存储文件名"
          clearable
          maxlength="255"
        />
        <el-input
          v-model="filters.uploaderId"
          aria-label="上传者 ID"
          placeholder="上传者 ID"
          clearable
          pattern="[1-9][0-9]{0,18}"
        />
        <el-select
          v-model="filters.mimeType"
          aria-label="文件格式"
          placeholder="全部格式"
          clearable
        >
          <el-option label="PNG" value="image/png" />
          <el-option label="JPEG" value="image/jpeg" />
          <el-option label="WebP" value="image/webp" />
          <el-option label="MP3" value="audio/mpeg" />
          <el-option label="WAV" value="audio/wav" />
          <el-option label="OGG / Opus" value="audio/ogg" />
          <el-option label="FLAC" value="audio/flac" />
          <el-option label="M4A" value="audio/mp4" />
          <el-option label="AAC" value="audio/aac" />
          <el-option label="LRC / TXT" value="text/plain" />
          <el-option label="JSON 歌词" value="application/json" />
        </el-select>
        <el-button type="primary" native-type="submit">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </form>
    </el-card>
    <RequestError :message="error" @retry="load()" />
    <el-card shadow="never">
      <div class="card-heading">
        <h2>文件列表</h2>
        <el-button class="action-icon-button" aria-label="刷新列表" @click="load()">
          <AdminIcon name="refresh" />
        </el-button>
      </div>
            <BatchActions
        ref="batch" :resource="fileApi.resource" id-key="fileId"
        :rows="rows" :table="batchTable" :actions="batchActions"
        :disabled="loading || busy || !!error" @completed="load()"
      />
      <el-table
        ref="batchTable"
        @selection-change="batch?.select"
        v-if="!error"
        v-loading="loading || busy || batch?.busy"
        :data="rows"
        row-key="fileId"
        border
        stripe
        empty-text="暂无文件"
      >
        <el-table-column v-if="batchActions.length" type="selection" width="48" fixed="left" :selectable="batch?.selectable" />
        <el-table-column prop="originalName" label="原始文件名" min-width="220" show-overflow-tooltip />
        <el-table-column prop="storedName" label="存储文件名" min-width="220" show-overflow-tooltip />
        <el-table-column prop="fileId" label="文件 ID" min-width="175" />
        <el-table-column prop="mimeType" label="类型" width="120" />
        <el-table-column label="用途" width="100">
          <template #default="{ row }">{{ fileUsage(row) }}</template>
        </el-table-column>
        <el-table-column label="大小" width="130" align="right">
          <template #default="{ row }">{{ formatCount(row.sizeBytes) }} B</template>
        </el-table-column>
        <el-table-column label="存储" width="90">
          <template #default="{ row }">
            <AdminBadge :tone="storageTones[row.storageType]">{{ row.storageType }}</AdminBadge>
          </template>
        </el-table-column>
        <el-table-column label="上传时间" width="180" align="right">
          <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" align="right" width="140">
          <template #default="{ row }">
            <el-button type="primary" link @click="openDetail(row.fileId)">详情</el-button>
            <el-button type="danger" v-if="can('blog:file:delete')" link @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <ListPager
        :page="page"
        :page-size="pageSize"
        :total="total"
        :total-pages="totalPages"
        :loading="loading || busy"
        @change="changePage"
        @size-change="changePageSize"
      />
    </el-card>
    <el-dialog v-model="detailVisible" title="文件详情" width="760px" @close="releasePreview">
      <RequestError v-if="detailError" :message="detailError" @retry="openDetail(detailId)" />
      <p v-else-if="!detail" role="status">正在加载文件详情…</p>
      <template v-else>
        <el-descriptions class="file-detail" :column="2" border>
          <el-descriptions-item label="原始文件名" :span="2">{{ detail.originalName }}</el-descriptions-item>
          <el-descriptions-item label="存储文件名" :span="2">{{ detail.storedName }}</el-descriptions-item>
          <el-descriptions-item v-if="detail.url" label="CDN 地址" :span="2">{{ detail.url }}</el-descriptions-item>
          <el-descriptions-item label="文件 ID">{{ detail.fileId }}</el-descriptions-item>
          <el-descriptions-item label="上传者 ID">{{ detail.uploaderId }}</el-descriptions-item>
          <el-descriptions-item label="类型">{{ detail.mimeType }}</el-descriptions-item>
          <el-descriptions-item label="大小">{{ formatCount(detail.sizeBytes) }} B</el-descriptions-item>
          <el-descriptions-item label="用途">{{ fileUsage(detail) }}</el-descriptions-item>
          <el-descriptions-item label="存储">
            <AdminBadge :tone="storageTones[detail.storageType]">{{ detail.storageType }}</AdminBadge>
          </el-descriptions-item>
          <el-descriptions-item label="上传时间" :span="2">{{ formatTime(detail.createTime) }}</el-descriptions-item>
        </el-descriptions>
        <div class="card-heading preview-heading"><h2>文件预览</h2></div>
        <RequestError v-if="previewError" :message="previewError" @retry="loadPreview" />
        <p v-else-if="previewLoading" role="status">正在加载预览…</p>
        <ImagePreview
          v-else-if="previewUrl && detail.mimeType.startsWith('image/')"
          :object-url="previewUrl"
          :alt="detail.originalName"
          class="file-preview"
        />
        <audio
          v-else-if="detailVisible && detail.mimeType.startsWith('audio/')"
          :src="fileApi.contentUrl(detail.fileId)"
          :aria-label="detail.originalName"
          controls preload="metadata"
          @error="previewError = '播放失败，请检查音频文件或访问权限。'"
        />
        <pre v-else class="lyric-preview">{{ previewText }}</pre>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.files-upload-progress {
  margin-bottom: 16px;
}

.file-detail {
  overflow-wrap: anywhere;
}

.preview-heading {
  margin-top: 20px;
}

.file-preview {
  width: fit-content;
  height: auto;
  padding: 0;
  border: 0;
  background: transparent;
}

.file-preview :deep(img) {
  max-height: 45vh;
}

audio {
  max-width: 100%;
}

.lyric-preview {
  max-height: 480px;
  overflow: auto;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
</style>
