<script setup>
/**
 * 音乐管理页面 - 提供后台站点背景音乐曲目的展示、试听与维护界面
 * 支持按展示状态分栏和关键词筛选，提供音频/封面/歌词上传、音频内嵌元数据自动解析与字段覆写恢复、列表在线试听、手动排序以及批量展示/隐藏/删除。
 */
import { nullable, useFormError } from '@/utils/form.js'
import * as musicApi from '@/api/music.js'
import * as fileApi from '@/api/file.js'
import RowMoreActions from '@/components/table/RowMoreActions.vue'
import { Headset, RefreshLeft, Refresh } from '@element-plus/icons-vue'
import ImagePreview from '@/components/media/ImagePreview.vue'
import ImageUploadField from '@/components/form/ImageUploadField.vue'
import FileUploadButton from '@/components/form/FileUploadButton.vue'
import FileUploadProgress from '@/components/form/FileUploadProgress.vue'
import { onBeforeUnmount, onDeactivated, onMounted, reactive, ref, computed, watch } from 'vue'
import { prepareBatch, syncRowStatus, batchStatus } from '@/utils/batch.js'
import { can } from '@/stores/session.js'
import { formatTime } from '@/utils/format.js'
import { useDialogRequest, useList } from '@/composables/useList.js'
import ListPager from '@/components/common/ListPager.vue'
import RequestError from '@/components/common/RequestError.vue'
import BatchActions from '@/components/table/BatchActions.vue'
import ManualOrder from '@/components/table/ManualOrder.vue'
import RowStatusActions from '@/components/table/RowStatusActions.vue'
import StatusTag from '@/components/common/StatusTag.vue'
import AdminIcon from '@/components/common/AdminIcon.vue'
import AdminBadge from '@/components/common/AdminBadge.vue'

// 表单错误提示与歌词格式徽标色调映射
const { formError, reportFormError } = useFormError()
const lyricTones = { lrc: 'teal', json: 'indigo', txt: 'bronze' }

// 音乐分页列表状态
const {
  filters, rows, page, pageSize, total, totalPages, loading, error, load, reset, changePage, changePageSize,
} = useList(
  musicApi.resource,
  { keyword: '', status: '' },
)

// 编辑弹窗、提交/删除/上传状态、上传权限与曲目表单模型
const dialog = ref(false)
const saving = ref(false)
const deleting = ref(false)
const uploading = ref('')
const uploadPercentage = ref(null)
const canUpload = computed(() => can('blog:file:upload') && can('blog:file:query'))
const id = ref('')
const initialStatus = ref(1)
const form = reactive({
  title: '',
  artist: '',
  album: '',
  overrideFields: new Set(),
  durationSeconds: null,
  coverUrl: '',
  audioUrl: '',
  lyricUrl: '',
  lyricType: '',
  sortOrder: 0,
  status: 1
})

// 音频内嵌元数据解析状态、上传文件名回退标题与可解析文本字段配置
const audioFileId = ref(null)
const metadata = ref(null)
const metadataBusy = ref(false)
const filenameTitle = ref('')
const textFields = [
  { key: 'title', label: '曲目标题', field: 'TITLE' },
  { key: 'artist', label: '歌手 / 作者', field: 'ARTIST' },
  { key: 'album', label: '专辑', field: 'ALBUM' }
]
let metadataController

/**
 * 从站内音乐附件访问路径中提取字符串文件 ID
 * 支持相对路径及同源完整 URL，外链地址返回 null。
 *
 * @param {string} url 音频地址
 * @returns {string|null} 提取出的文件 ID，非站内音频地址时返回 null
 */
function musicFileId(url) {
  const value = url.trim()
  const path = value.startsWith(location.origin + '/') ? value.slice(location.origin.length) : value
  return path.match(/^\/api\/v1\/blog\/music\/files\/([1-9]\d*)\/content$/)?.[1] ?? null
}

/**
 * 将音频解析出的默认元数据回填至表单中未被人工覆盖的字段
 * 标题在元数据为空时回退使用上传文件名；歌词地址和格式成对同步更新。
 *
 * @returns {void}
 */
function applyDefaults() {
  const data = metadata.value?.data
  for (const { key, field } of textFields) {
    if (!form.overrideFields.has(field)) {
      form[key] = data?.[key] || ''
    }
  }
  if (!form.overrideFields.has('TITLE') && !form.title) {
    form.title = filenameTitle.value
  }
  if (!form.overrideFields.has('DURATION')) {
    form.durationSeconds = data?.durationSeconds ?? null
  }
  if (!form.overrideFields.has('COVER')) {
    form.coverUrl = data?.coverUrl || ''
  }
  if (!form.overrideFields.has('LYRIC')) {
    form.lyricUrl = data?.lyricUrl || ''
    form.lyricType = data?.lyricType || ''
  }
}

/**
 * 切换表单音频地址并联动重置关联的文件 ID 与自动解析字段
 * 支持 CDN 上传后显式传入文件 ID，确保外链场景仍可触发音频元数据解析。
 *
 * @param {string} url 新的音频地址
 * @param {string} [title=''] 从本地文件名提取的候选曲名
 * @param {string|null} [explicitFileId=null] 显式指定的文件 ID
 * @returns {void}
 */
function changeAudio(url, title = '', explicitFileId = null) {
  const fileId = explicitFileId ?? musicFileId(url)
  form.audioUrl = url
  if (fileId === audioFileId.value) {
    return
  }
  filenameTitle.value = title
  // 同步触发元数据监听，先清掉旧缓存，再回填新文件名兜底标题
  audioFileId.value = fileId
  applyDefaults()
}

/**
 * 读取或强制重新解析当前站内音频的内嵌元数据
 * 仅回填未被人工修改的字段，避免覆盖请求期间用户的手工录入。
 *
 * @param {boolean} [reparse=false] 为 true 时触发服务端重新解析音频标签
 * @returns {Promise<void>} 元数据解析请求 Promise
 */
async function loadMetadata(reparse = false) {
  // 1. 切换音频或关闭弹窗时中止旧请求，非重新解析模式下先清除旧元数据缓存
  metadataController?.abort()
  metadataBusy.value = false
  if (!reparse) {
    metadata.value = null
  }
  const fileId = audioFileId.value
  if (!dialog.value || !fileId || !can('blog:file:query')) {
    return
  }
  const controller = new AbortController()
  metadataController = controller
  metadataBusy.value = true
  try {
    // 2. 按文件 ID 读取或触发重解析，成功后回填默认字段并提示解析结果
    const result = reparse
      ? await fileApi.reparseAudioMetadata(fileId, controller.signal)
      : await fileApi.getAudioMetadata(fileId, controller.signal)
    if (controller.signal.aborted) {
      return
    }
    metadata.value = result
    applyDefaults()
    if (['EMPTY', 'UNSUPPORTED', 'FAILED'].includes(result.data.parseStatus)) {
      ElMessage.info('未读取到内嵌信息，可手动填写')
    } else if (reparse) {
      ElMessage.success('音频已重新解析')
    }
  } catch (failure) {
    if (!controller.signal.aborted) {
      ElMessage.error(failure.message)
    }
  } finally {
    if (!controller.signal.aborted) {
      metadataBusy.value = false
    }
  }
}

// 同步监听弹窗开合与音频文件 ID 变更，即时加载或取消音频元数据请求
watch([dialog, audioFileId], () => loadMetadata(), { flush: 'sync' })

/**
 * 判断指定字段当前是否支持恢复为音频解析默认值
 * 仅在已读取到音频元数据且该字段被手动修改过时返回 true。
 *
 * @param {string} field 覆写字段标识（如 TITLE、COVER、LYRIC）
 * @returns {boolean} 是否可恢复默认值
 */
function canRestore(field) {
  return metadata.value && form.overrideFields.has(field)
}

/**
 * 恢复指定字段或全部字段为音频解析默认值
 *
 * @param {string} [field] 指定要恢复的字段标识，省略时清空全部人工覆写标记
 * @returns {void}
 */
function restore(field) {
  if (field) {
    form.overrideFields.delete(field)
  } else {
    form.overrideFields.clear()
  }
  applyDefaults()
}

/**
 * 上传音乐封面、音频或歌词附件并写入对应表单字段
 * 由文件接口校验权限与清理失败残留；上传后仅写入表单，保存曲目后才正式建立公开引用。
 *
 * @param {File} file 待上传的本地文件
 * @param {'image'|'audio'|'lyric'} kind 附件类型
 * @returns {Promise<void>} 上传流程结束后的 Promise
 */
async function upload(file, kind) {
  if (saving.value || uploading.value) {
    return
  }
  uploading.value = kind
  try {
    // 1. 按附件类型映射业务用途并上传，同时汇报上传进度百分比
    const usage = { image: 'MUSIC_COVER', audio: 'SONG', lyric: 'LYRIC' }[kind]
    const result = await fileApi.uploadFile(file, kind, usage, (percentage) => {
      uploadPercentage.value = percentage
    })
    // 2. 启用 CDN 时优先写入直链，未启用时回退站内路径；音频仍携带 fileId 用于解析内嵌信息
    const url = result.file.url || fileApi.publicContentUrl(result.file.fileId)
    if (kind === 'audio') {
      const title = file.name.replace(/\.[^.]+$/, '').trim()
      changeAudio(url, [...title].slice(0, 200).join(''), result.file.fileId)
    } else if (kind === 'lyric') {
      form.overrideFields.add('LYRIC')
      form.lyricUrl = url
      form.lyricType = result.extension
    } else {
      form.overrideFields.add('COVER')
      form.coverUrl = url
    }
    ElMessage.success('文件已上传')
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    uploadPercentage.value = null
    uploading.value = ''
  }
}

/**
 * 手动编辑歌词地址时标记歌词覆写，清空地址时同步清空歌词格式
 *
 * @param {string} url 输入的歌词地址
 * @returns {void}
 */
function changeLyric(url) {
  form.overrideFields.add('LYRIC')
  if (!url.trim()) {
    form.lyricType = ''
  }
}

// 详情加载控制器，防止快速切换编辑行时旧请求覆盖表单
const dialogRequest = useDialogRequest()

/**
 * 打开新建或编辑音乐弹窗
 * 新增时清空元数据缓存并重置默认表单；编辑时查询最新曲目详情并回填覆写字段集合。
 *
 * @param {Object} [row] 待编辑的音乐行记录，新建时不传
 * @returns {Promise<void>|undefined} 编辑模式返回详情加载 Promise，新建模式无返回值
 */
function edit(row) {
  formError.value = ''
  if (saving.value) {
    return
  }
  // 1. 重置文件名兜底标题与音频文件 ID，新建时直接初始化空白表单
  filenameTitle.value = ''
  audioFileId.value = null
  if (!row) {
    dialogRequest.cancel()
    id.value = ''
    initialStatus.value = 1
    Object.assign(form, {
      title: '',
      artist: '',
      album: '',
      overrideFields: new Set(),
      durationSeconds: null,
      coverUrl: '',
      audioUrl: '',
      lyricUrl: '',
      lyricType: '',
      sortOrder: 0,
      status: 1
    })
    dialog.value = true
    return
  }
  // 2. 编辑时查询最新详情并回填表单、关联音频 ID 及覆写字段集合
  return dialogRequest.run(
    (signal) => musicApi.getDetail(row.musicId, signal),
    (result) => {
      id.value = row.musicId
      const data = result.data
      audioFileId.value = data.audioFileId
      initialStatus.value = data.status
      Object.assign(form, {
        title: data.title,
        artist: data.artist || '',
        album: data.album || '',
        overrideFields: new Set(data.overrideFields),
        durationSeconds: data.durationSeconds,
        coverUrl: data.coverUrl || '',
        audioUrl: data.audioUrl,
        lyricUrl: data.lyricUrl || '',
        lyricType: data.lyricType || '',
        sortOrder: data.sortOrder,
        status: data.status
      })
      dialog.value = true
    },
  )
}

/**
 * 校验并保存音乐曲目信息
 * 校验标题必填及歌词地址与格式成对规则；编辑时仅在展示状态变更后单独同步状态。
 *
 * @returns {Promise<void>} 保存完成后的 Promise
 */
async function save() {
  // 1. 校验互斥状态、曲目标题以及歌词地址与格式的成对填写规则
  if (uploading.value || saving.value || metadataBusy.value) {
    return
  }
  formError.value = ''
  if (!form.title.trim()) {
    formError.value = '请填写曲目标题'
    return
  }
  if (Boolean(form.lyricUrl.trim()) !== Boolean(form.lyricType)) {
    formError.value = '歌词地址和歌词格式必须同时填写或同时清空。'
    return
  }
  saving.value = true
  try {
    // 2. 整理覆写字段集合（文件名兜底标题仅在提交时记为人工覆写）并保存曲目基础资料
    const overrideFields = new Set(form.overrideFields)
    if (!metadata.value?.data.title && filenameTitle.value && form.title === filenameTitle.value) {
      overrideFields.add('TITLE')
    }
    const body = {
      album: nullable(form.album),
      overrideFields: musicApi.overrideFields.filter((field) => overrideFields.has(field)),
      title: form.title,
      artist: nullable(form.artist),
      durationSeconds: form.durationSeconds ?? null,
      coverUrl: nullable(form.coverUrl),
      audioUrl: form.audioUrl,
      lyricUrl: nullable(form.lyricUrl),
      lyricType: nullable(form.lyricType),
      sortOrder: form.sortOrder
    }
    if (!id.value) {
      body.status = form.status
    }
    await musicApi.save(id.value, body)
    // 3. 编辑模式下如展示状态变更则单独调用状态更新接口
    if (id.value && form.status !== initialStatus.value) {
      await syncRowStatus(musicApi.resource, id.value, 'batch-status', {
        status: form.status
      })
      initialStatus.value = form.status
    }
    dialog.value = false
    ElMessage.success('音乐已保存')
    load()
  } catch (failure) {
    reportFormError(failure)
  } finally {
    saving.value = false
  }
}

/**
 * 二次确认后删除单条音乐曲目记录
 *
 * @param {Object} row 当前音乐行记录
 * @returns {Promise<void>} 删除完成后的 Promise
 */
async function remove(row) {
  if (deleting.value || batch.value?.busy) {
    return
  }
  deleting.value = true
  try {
    // 1. 删除前弹窗确认曲目名称
    await ElMessageBox.confirm(`确认删除「${row.title}」？`, '删除音乐', {
      confirmButtonText: '删除',
      cancelButtonText: '取消'
    })
  } catch {
    deleting.value = false
    return
  }
  try {
    // 2. 确认后调用批量删除接口移除曲目并刷新列表
    const payload = prepareBatch('musicId', [row])
    await musicApi.deleteBatch(payload)
    ElMessage.success('音乐已删除')
    load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    deleting.value = false
  }
}

onMounted(load)

// 列表在线试听状态与当前全局 Audio 实例
const playingId = ref('')
let audioInstance = null

/**
 * 停止当前曲目试听并彻底释放浏览器 Audio 实例
 *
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
 * 切换指定曲目的在线试听与暂停状态
 * 站内音频通过后台会话 Cookie 拉流播放，失败时按媒体错误码提示具体原因。
 *
 * @param {Object} row 当前音乐行记录
 * @returns {Promise<void>} 播放启动或停止完成后的 Promise
 */
async function togglePlay(row) {
  if (playingId.value === row.musicId) {
    stopAudio()
    return
  }
  stopAudio()

  // 1. 解析播放地址（站内文件转为后台鉴权流地址）并创建 Audio 实例
  const fileId = musicFileId(row.audioUrl)
  const source = fileId ? fileApi.contentUrl(fileId) : row.audioUrl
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
    // 2. 启动播放并在浏览器拒绝或加载失败时走统一错误处理
    await audio.play()
  } catch {
    fail()
  }
}

/**
 * 将曲目时长（秒）格式化为 mm:ss 字符串
 * 缺失或非合法非负数值时返回占位符 “—”。
 *
 * @param {number|null|undefined} seconds 时长秒数
 * @returns {string} 格式化后的分钟秒数或占位符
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

// 列表数据变化、组件卸载或 KeepAlive 切走时停止试听并清理异步请求
watch(rows, stopAudio)
onBeforeUnmount(() => {
  metadataController?.abort()
  stopAudio()
})
onDeactivated(stopAudio)

/**
 * 切换顶部展示状态分栏并重置到第一页重新查询
 *
 * @param {number|''} status 状态筛选值，空字符串表示全部音乐
 * @returns {void}
 */
function switchStatus(status) {
  filters.status = status
  load(true)
}

// 批量操作组件、表格引用及按权限生成的批量操作配置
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
        :disabled="loading || !!error || deleting" @completed="load()"
      />
      <el-table
        ref="batchTable"
        @selection-change="batch?.select"
        v-if="!error"
        v-loading="loading || deleting || batch?.busy"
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
        <el-table-column label="专辑" min-width="130" show-overflow-tooltip>
          <template #default="{ row }">{{ row.album || '—' }}</template>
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
      destroy-on-close
      :close-on-click-modal="false"
      :show-close="!saving && !uploading"
      :close-on-press-escape="!saving && !uploading"
    >
      <form class="edit-form" @submit.prevent="save" :aria-busy="saving">
        <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
        <div class="file-url-row">
          <label>
            音频地址
            <el-input
              :model-value="form.audioUrl"
              @update:model-value="changeAudio"
              maxlength="2048"
              required
              :disabled="uploading === 'audio'"
            />
          </label>
          <FileUploadButton
            v-if="canUpload"
            kind="audio"
            :disabled="saving || !!uploading"
            :loading="uploading === 'audio'"
            @select="upload($event, 'audio')"
            >上传音频</FileUploadButton
          >
        </div>
        <FileUploadProgress
          v-if="uploading === 'audio'"
          label="音频"
          :percentage="uploadPercentage"
        />
        <div v-if="audioFileId && can('blog:file:query')" class="metadata-actions">
          <el-button
            v-if="!metadata"
            link
            type="primary"
            :icon="Refresh"
            :loading="metadataBusy"
            :disabled="saving || !!uploading"
            @click="loadMetadata()"
            >读取内嵌信息</el-button
          >
          <el-button
            v-else-if="canUpload"
            link
            type="primary"
            :icon="Refresh"
            :loading="metadataBusy"
            :disabled="saving || !!uploading"
            @click="loadMetadata(true)"
            >重新解析音频</el-button
          >
          <el-button
            v-if="metadata && form.overrideFields.size"
            link
            type="primary"
            :icon="RefreshLeft"
            :disabled="saving || !!uploading || metadataBusy"
            @click="restore()"
            >恢复全部默认</el-button
          >
        </div>
        <div v-for="{ key, label, field } in textFields" :key="key" class="file-url-row">
          <label>
            {{ label }}
            <el-input
              v-model="form[key]"
              maxlength="200"
              :required="key === 'title'"
              @input="form.overrideFields.add(field)"
            />
          </label>
          <el-button
            v-if="canRestore(field)"
            link
            type="primary"
            :icon="RefreshLeft"
            :disabled="saving || !!uploading || metadataBusy"
            @click="restore(field)"
            >恢复默认</el-button
          >
        </div>
        <div class="file-url-row">
          <ImageUploadField
            v-model="form.coverUrl"
            class="music-cover"
            @update:model-value="form.overrideFields.add('COVER')"
            label="封面地址"
            type="text"
            :fallback-icon="Headset"
            :can-upload="canUpload"
            :upload-disabled="saving || !!uploading"
            :uploading="uploading === 'image'"
            :percentage="uploadPercentage"
            @select="upload($event, 'image')"
          />
          <el-button
            v-if="canRestore('COVER')"
            link
            type="primary"
            :icon="RefreshLeft"
            :disabled="saving || !!uploading || metadataBusy"
            @click="restore('COVER')"
            >恢复默认</el-button
          >
        </div>
        <div class="file-url-row">
          <label>
            时长（秒，留空为未知）
            <el-input-number
              v-model="form.durationSeconds"
              @update:model-value="form.overrideFields.add('DURATION')"
              :min="0"
              :max="4294967295"
              :precision="0"
            />
          </label>
          <el-button
            v-if="canRestore('DURATION')"
            link
            type="primary"
            :icon="RefreshLeft"
            :disabled="saving || !!uploading || metadataBusy"
            @click="restore('DURATION')"
            >恢复默认</el-button
          >
        </div>
        <div class="file-url-row lyric-row">
          <label>
            歌词地址
            <el-input
              v-model="form.lyricUrl"
              @input="changeLyric"
              maxlength="2048"
              :disabled="uploading === 'lyric'"
            />
          </label>
          <FileUploadButton
            v-if="canUpload"
            kind="lyric"
            :disabled="saving || !!uploading"
            :loading="uploading === 'lyric'"
            @select="upload($event, 'lyric')"
            >上传歌词</FileUploadButton
          >
          <el-button
            v-if="canRestore('LYRIC')"
            link
            type="primary"
            :icon="RefreshLeft"
            :disabled="saving || !!uploading || metadataBusy"
            @click="restore('LYRIC')"
            >恢复默认</el-button
          >
        </div>
        <FileUploadProgress
          v-if="uploading === 'lyric'"
          label="歌词"
          :percentage="uploadPercentage"
        />
        <label>
          歌词格式
          <el-radio-group
            v-model="form.lyricType"
            @change="form.overrideFields.add('LYRIC')"
            :disabled="uploading === 'lyric'"
          >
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
            :disabled="saving || (Boolean(id) && !can('blog:music:update', true))"
          />
        </label>
        <div class="dialog-actions">
          <el-button :disabled="saving || !!uploading" @click="dialog = false">取消</el-button>
          <el-button
            type="primary"
            native-type="submit"
            :loading="saving"
            :disabled="!!uploading || metadataBusy"
          >
            <template v-if="uploading">{{
              uploadPercentage === 100 ? '正在保存文件' : '正在上传文件'
            }}</template>
            <template v-else>保存音乐</template>
          </el-button>
        </div>
      </form>
    </el-dialog>
  </section>
</template>

<style scoped>
.music-cover {
  flex: 1;
  min-width: 0;
}

.lyric-row {
  flex-wrap: wrap;
}

.lyric-row > label {
  flex-basis: 160px;
}

.metadata-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
</style>
