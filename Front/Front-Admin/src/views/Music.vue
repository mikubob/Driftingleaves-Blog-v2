<script setup>
import * as musicApi from '@/api/music.js'
import * as fileApi from '@/api/file.js'
import RowMoreActions from '@/components/table/RowMoreActions.vue'
import { Headset } from '@element-plus/icons-vue'
import ImagePreview from '@/components/media/ImagePreview.vue'
import ImageUploadField from '@/components/form/ImageUploadField.vue'
import FileUploadButton from '@/components/form/FileUploadButton.vue'
import FileUploadProgress from '@/components/form/FileUploadProgress.vue'
import { onBeforeUnmount, onDeactivated, onMounted, reactive, ref, computed, watch } from 'vue'
import { prepareBatch, syncRowStatus, batchStatus } from '@/utils/batch.js'
import { can } from '@/stores/session.js'
import { formatTime } from '@/utils/format.js'
import { nullable } from '@/utils/form.js'
import { useList } from '@/composables/useList.js'
import ListPager from '@/components/common/ListPager.vue'
import RequestError from '@/components/common/RequestError.vue'
import BatchActions from '@/components/table/BatchActions.vue'
import ManualOrder from '@/components/table/ManualOrder.vue'
import RowStatusActions from '@/components/table/RowStatusActions.vue'
import StatusTag from '@/components/common/StatusTag.vue'
import AdminIcon from '@/components/common/AdminIcon.vue'
import AdminBadge from '@/components/common/AdminBadge.vue'

const lyricTones = { lrc: 'teal', json: 'indigo', txt: 'bronze' }

const {
  filters, rows, page, pageSize, total, totalPages, loading, error, load, reset, changePage, changePageSize,
} = useList(
  musicApi.resource,
  { keyword: '', status: '' },
)
const dialog = ref(false)
const saving = ref(false)
const uploading = ref('')
const uploadPercentage = ref(null)
const canUpload = computed(() => can('blog:file:upload') && can('blog:file:query'))
const id = ref('')
const revision = ref('')
const initialStatus = ref(1)
const form = reactive({
  title: '',
  artist: '',
  durationSeconds: null,
  coverUrl: '',
  audioUrl: '',
  lyricUrl: '',
  lyricType: '',
  sortOrder: 0,
  status: 1,
})

/**
 * 上传音乐附件，由文件接口检查权限并处理失败清理；成功后填写表单，保存曲目后才建立公开引用。
 * @param {File} file 待上传文件
 * @param {string} kind 文件类型
 * @returns {Promise<void>}
 */
async function upload(file, kind) {
  if (saving.value || uploading.value) {
    return
  }
  uploading.value = kind
  try {
    const usage = { image: 'MUSIC_COVER', audio: 'SONG', lyric: 'LYRIC' }[kind]
    // 1. 按附件类型上传并同步进度。
    const result = await fileApi.uploadFile(file, kind, usage, (percentage) => {
      uploadPercentage.value = percentage
    })
    const field = { image: 'coverUrl', audio: 'audioUrl', lyric: 'lyricUrl' }[kind]
    form[field] = `/api/v1/blog/music/files/${result.file.fileId}/content`
    // 2. 根据附件类型更新表单，歌词还需区分格式。
    if (kind === 'lyric') {
      form.lyricType = result.extension
    }
    ElMessage.success('文件已上传，请保存音乐；未使用文件可在文件管理中清理。')
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    uploadPercentage.value = null
    uploading.value = ''
  }
}

let editController

/**
 * 取消未完成的音乐详情拉取请求，防止快速切换记录时旧响应覆盖表单。
 * @returns {void}
 */
function cancelEditLoad() {
  editController?.abort()
  editController = undefined
}

/**
 * 打开新增或编辑表单。
 * @param {Object} row 当前记录，新增时省略
 * @returns {Promise<void>}
 */
async function edit(row) {
  // 1. 取消上次加载，新增时直接初始化表单。
  cancelEditLoad()
  if (!row) {
    id.value = ''
    revision.value = ''
    initialStatus.value = 1
    Object.assign(form, {
      title: '',
      artist: '',
      durationSeconds: null,
      coverUrl: '',
      audioUrl: '',
      lyricUrl: '',
      lyricType: '',
      sortOrder: 0,
      status: 1,
    })
    dialog.value = true
    return
  }
  // 2. 编辑时只回填当前请求的详情和版本，忽略已取消的响应。
  const controller = new AbortController()
  editController = controller
  try {
    const result = await musicApi.getDetail(row.musicId, controller.signal)
    if (controller.signal.aborted) {
      return
    }
    id.value = row.musicId
    revision.value = result.revision
    const data = result.data
    initialStatus.value = data.status
    Object.assign(form, {
      title: data.title,
      artist: data.artist || '',
      durationSeconds: data.durationSeconds,
      coverUrl: data.coverUrl || '',
      audioUrl: data.audioUrl,
      lyricUrl: data.lyricUrl || '',
      lyricType: data.lyricType || '',
      sortOrder: data.sortOrder,
      status: data.status,
    })
    dialog.value = true
  } catch (failure) {
    if (failure?.name === 'AbortError' || controller.signal.aborted) {
      return
    }
    ElMessage.error(failure.message)
  }
}

/**
 * 保存曲目。
 * @returns {Promise<void>}
 */
async function save() {
  if (uploading.value || saving.value) {
    return
  }
  if (Boolean(form.lyricUrl.trim()) !== Boolean(form.lyricType)) {
    ElMessage.error('歌词地址和歌词格式必须同时填写或同时清空。')
    return
  }
  saving.value = true
  try {
    const body = {
      title: form.title,
      artist: nullable(form.artist),
      durationSeconds: form.durationSeconds ?? null,
      coverUrl: nullable(form.coverUrl),
      audioUrl: form.audioUrl,
      lyricUrl: nullable(form.lyricUrl),
      lyricType: nullable(form.lyricType),
      sortOrder: form.sortOrder,
    }
    if (!id.value) {
      body.status = form.status
    }
    // 1. 先保存资料，编辑时用详情版本检查并发修改。
    const saved = await musicApi.save(id.value, body, revision.value)
    if (saved?.revision) {
      revision.value = saved.revision
    }
    if (id.value && form.status !== initialStatus.value) {
      // 2. 状态有变化才单独更新，使用保存后的版本，缺失时再查详情。
      await syncRowStatus(musicApi.resource, 'musicId', id.value, saved?.revision, 'batch-status', {
        status: form.status,
      })
      initialStatus.value = form.status
    }
    dialog.value = false
    ElMessage.success('音乐已保存')
    load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    saving.value = false
  }
}

/**
 * 确认后删除记录。
 * @param {Object} row 当前记录
 * @returns {Promise<void>}
 */
async function remove(row) {
  try {
    // 1. 删除前确认对象及影响范围。
    await ElMessageBox.confirm(`确认删除「${row.title}」？`, '删除音乐', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    const payload = await prepareBatch(musicApi.resource, 'musicId', [row])
    // 2. 确认后通过批量接口提交当前记录。
    await musicApi.deleteBatch(payload)
    ElMessage.success('音乐已删除')
    load()
  } catch (failure) {
    ElMessage.error(failure.message)
  }
}

onMounted(load)

const playingId = ref('')
let audioInstance = null

/**
 * 停止当前试听并释放音频实例。
 * @returns {void}
 */
function stopAudio() {
  if (audioInstance) {
    audioInstance.onended = null
    audioInstance.onerror = null
    audioInstance.pause()
    audioInstance.removeAttribute('src')
    audioInstance.load()
    audioInstance = null
  }
  playingId.value = ''
}

/**
 * 切换列表曲目的试听与暂停状态。
 * @param {Object} row 当前记录
 * @returns {Promise<void>}
 */
async function togglePlay(row) {
  if (playingId.value === row.musicId) {
    stopAudio()
    return
  }
  stopAudio()

  // 站内音频用后台会话 Cookie 读取，浏览器负责缓冲和分段请求。
  const fileId = row.audioUrl.match(/^\/api\/v1\/blog\/music\/files\/([1-9]\d*)\/content$/)?.[1]
  const source = fileId ? fileApi.contentUrl(fileId) : row.audioUrl
  // 1. 为当前曲目创建播放器。
  const audio = new Audio(source)
  audioInstance = audio
  playingId.value = row.musicId
  const fail = () => {
    if (audioInstance !== audio) {
      return
    }
    const code = audio.error?.code
    stopAudio()
    if (code === MediaError.MEDIA_ERR_DECODE) {
      ElMessage.error('浏览器无法解码此音频，请检查文件或换用其他格式。')
    } else if (code === MediaError.MEDIA_ERR_SRC_NOT_SUPPORTED) {
      ElMessage.error('音频地址不可用或浏览器不支持此格式。')
    } else {
      ElMessage.error('音频加载失败，请检查网络或访问权限。')
    }
  }
  audio.onended = stopAudio
  audio.onerror = fail
  try {
    // 2. 等待浏览器确认播放，失败时提示用户。
    await audio.play()
  } catch {
    fail()
  }
}

/**
 * 将秒数格式化为 mm:ss，空值或无效值显示占位符。
 * @param {number} seconds 秒数
 * @returns {string} 分钟和秒数或占位符
 */
function formatDuration(seconds) {
  if (typeof seconds !== 'number' || !Number.isFinite(seconds) || seconds < 0) {
    return '—'
  }
  const totalSeconds = Math.floor(seconds)
  const mins = Math.floor(totalSeconds / 60)
  const secs = String(totalSeconds % 60).padStart(2, '0')
  return `${mins}:${secs}`
}

watch(rows, stopAudio)
onBeforeUnmount(() => {
  cancelEditLoad()
  stopAudio()
})
onDeactivated(() => {
  cancelEditLoad()
  stopAudio()
})

/**
 * 切换顶部展示状态分栏并立即查询第一页。
 * @param {number|''} status 状态筛选值，空串表示全部
 * @returns {void}
 */
function switchStatus(status) {
  filters.status = status
  load(true)
}

const batch = ref(null)
const batchTable = ref(null)
const batchActions = computed(() => {
  const actions = []
  if (can('blog:music:update', true)) {
    actions.push(
      {
        label: '批量展示', type: 'success', ...batchStatus, body: { status: 1 },
      },
      {
        label: '批量隐藏', type: 'warning', ...batchStatus, body: { status: 0 },
      },
    )
  }
  if (can('blog:music:delete', true)) {
    actions.push({
      label: '批量删除',
      path: 'batch-delete',
      danger: true,
      warning: '仅清理曲目元数据，不删除外部音频。',
    })
  }
  return actions
})
</script>

<template>
  <section>
    <div class="page-header">
      <div>
        <h1>音乐管理</h1>
      </div>
      <el-button v-if="can('blog:music:create', true)" type="primary" @click="edit()">
        <AdminIcon name="plus" />
        新建音乐
      </el-button>
    </div>
    <div class="page-tabs">
      <button
        v-for="tab in [
          { value: '', label: '全部音乐' },
          { value: 1, label: '展示中' },
          { value: 0, label: '已隐藏' },
        ]"
        :key="String(tab.value)"
        :class="{ active: filters.status === tab.value }"
        @click="switchStatus(tab.value)"
      >
        {{ tab.label }}
      </button>
    </div>
    <el-card class="filter-card" shadow="never">
      <form class="filter-form" @submit.prevent="load(true)">
        <el-input
          v-model="filters.keyword"
          aria-label="搜索关键词"
          placeholder="搜索曲目名称或歌手"
          maxlength="100"
          clearable
        />
        <el-button type="primary" native-type="submit">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </form>
    </el-card>
    <RequestError :message="error" @retry="load()" />
    <el-card shadow="never">
      <div class="card-heading">
        <h2>音乐列表</h2>
        <div class="heading-actions">
          <ManualOrder
            v-if="can('blog:music:update', true)"
            :resource="musicApi.resource"
            :disabled="loading || !!error || batch?.busy"
            @saved="load()"
          />
          <el-button class="action-icon-button" aria-label="刷新列表" @click="load()">
            <AdminIcon name="refresh" />
          </el-button>
        </div>
      </div>
            <BatchActions
        ref="batch" :resource="musicApi.resource" id-key="musicId"
        :rows="rows" :table="batchTable" :actions="batchActions"
        :disabled="loading || !!error" @completed="load()"
      />
      <el-table
        ref="batchTable"
        @selection-change="batch?.select"
        v-if="!error"
        v-loading="loading || batch?.busy"
        :data="rows"
        row-key="musicId"
        border
        stripe
        empty-text="暂无音乐"
      >
        <el-table-column v-if="batchActions.length" type="selection" width="48" fixed="left" :selectable="batch?.selectable" />
        <el-table-column label="封面" width="76" align="center">
          <template #default="{ row }">
            <ImagePreview v-if="row.coverUrl" :src="row.coverUrl" :alt="row.title" compact />
            <span v-else class="muted-text">—</span>
          </template>
        </el-table-column>
        <el-table-column prop="title" label="曲目名称" min-width="160" show-overflow-tooltip />
        <el-table-column label="歌手" min-width="130" show-overflow-tooltip>
          <template #default="{ row }">{{ row.artist || '—' }}</template>
        </el-table-column>
        <el-table-column label="时长" width="80" align="right">
          <template #default="{ row }">{{ formatDuration(row.durationSeconds) }}</template>
        </el-table-column>
        <el-table-column label="歌词" width="85" align="center">
          <template #default="{ row }">
            <AdminBadge v-if="row.lyricType" :tone="lyricTones[row.lyricType]">{{ row.lyricType.toUpperCase() }}</AdminBadge>
            <span v-else>{{ row.lyricUrl ? '有' : '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="sortOrder" label="排序" width="80" align="right" />
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }"><StatusTag :value="row.status" kind="display" /></template>
        </el-table-column>
        <el-table-column label="更新时间" width="180" align="right">
          <template #default="{ row }">{{ formatTime(row.updateTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" align="right" width="280" fixed="right">
          <template #default="{ row }">
            <el-button
              type="primary"
              link
              :disabled="!row.audioUrl?.trim() || batch?.busy"
              @click="togglePlay(row)"
            >
              {{ playingId === row.musicId ? '暂停' : '试听' }}
            </el-button>
            <RowStatusActions :row="row" :actions="batchActions" :batch="batch" :disabled="loading" />
            <RowMoreActions :items="[
              {
                label: '编辑',
                allowed: can('blog:music:update', true),
                run: () => edit(row),
              },
              {
                label: '删除',
                allowed: can('blog:music:delete', true),
                run: () => remove(row),
                danger: true,
              },
            ]" />
          </template>
        </el-table-column>
      </el-table>
      <ListPager
        :page="page"
        :page-size="pageSize"
        :total="total"
        :total-pages="totalPages"
        :loading="loading"
        @change="changePage"
        @size-change="changePageSize"
      />
    </el-card>
    <el-dialog
      v-model="dialog"
      :title="id ? '编辑音乐' : '新建音乐'"
      width="620px"
      :close-on-click-modal="false"
      :show-close="!saving && !uploading"
      :close-on-press-escape="!saving && !uploading"
    >
      <form class="edit-form" @submit.prevent="save" :aria-busy="saving">
        <label>
          曲目标题
          <el-input v-model="form.title" type="text" maxlength="200" required />
        </label>
        <label>
          歌手 / 作者
          <el-input v-model="form.artist" type="text" maxlength="200" />
        </label>
        <div class="file-url-row">
          <label>
            音频地址
            <el-input v-model="form.audioUrl" maxlength="2048" required :disabled="uploading === 'audio'" />
          </label>
          <FileUploadButton
            v-if="canUpload"
            kind="audio"
            :disabled="saving || !!uploading"
            :loading="uploading === 'audio'"
            @select="upload($event, 'audio')"
          >上传音频</FileUploadButton>
        </div>
        <FileUploadProgress v-if="uploading === 'audio'" label="音频" :percentage="uploadPercentage" />
        <ImageUploadField
          v-model="form.coverUrl"
          label="封面地址"
          type="text"
          :fallback-icon="Headset"
          :can-upload="canUpload"
          :upload-disabled="saving || !!uploading"
          :uploading="uploading === 'image'"
          :percentage="uploadPercentage"
          @select="upload($event, 'image')"
        />
        <label>
          时长（秒，留空为未知）
          <el-input-number
            v-model="form.durationSeconds"
            :min="0"
            :max="4294967295"
            :precision="0"
          />
        </label>
        <div class="file-url-row">
          <label>
            歌词地址
            <el-input v-model="form.lyricUrl" maxlength="2048" :disabled="uploading === 'lyric'" />
          </label>
          <FileUploadButton
            v-if="canUpload"
            kind="lyric"
            :disabled="saving || !!uploading"
            :loading="uploading === 'lyric'"
            @select="upload($event, 'lyric')"
          >上传歌词</FileUploadButton>
        </div>
        <FileUploadProgress v-if="uploading === 'lyric'" label="歌词" :percentage="uploadPercentage" />
        <label>
          歌词格式
          <el-radio-group v-model="form.lyricType" :disabled="uploading === 'lyric'">
            <el-radio value="">无</el-radio>
            <el-radio value="lrc">LRC</el-radio>
            <el-radio value="json">JSON</el-radio>
            <el-radio value="txt">TXT</el-radio>
          </el-radio-group>
        </label>
        <label>
          排序
          <el-input-number
            v-model="form.sortOrder"
            :precision="0"
            :min="-2147483648"
            :max="2147483647"
          />
        </label>
        <label>
          展示音乐
          <el-switch
            v-model="form.status"
            :active-value="1"
            :inactive-value="0"
            :disabled="Boolean(id) && !can('blog:music:update', true)"
          />
        </label>
        <div class="dialog-actions">
          <el-button :disabled="saving || !!uploading" @click="dialog = false">取消</el-button>
          <el-button type="primary" native-type="submit" :loading="saving" :disabled="!!uploading">
            <template v-if="uploading">{{ uploadPercentage === 100 ? '正在保存文件' : '正在上传文件' }}</template>
            <template v-else>保存音乐</template>
          </el-button>
        </div>
      </form>
    </el-dialog>
  </section>
</template>
