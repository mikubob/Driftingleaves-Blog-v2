<script setup>
import { useFormError } from '@/composables/useFormError.js'
import * as experienceApi from '@/api/experience.js'
import RowMoreActions from '@/components/table/RowMoreActions.vue'
import DisplayImageField from '@/components/form/DisplayImageField.vue'
import ImagePreview from '@/components/media/ImagePreview.vue'
import ResourceDetail from '@/components/common/ResourceDetail.vue'
import { computed, defineAsyncComponent, onBeforeUnmount, onDeactivated, onMounted, reactive, ref } from 'vue'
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
import AdminBadge from '@/components/common/AdminBadge.vue'
import AdminIcon from '@/components/common/AdminIcon.vue'

const { formError, reportFormError } = useFormError()

const MarkdownPreview = defineAsyncComponent(() => import('@/components/media/MarkdownPreview.vue'))
const textEncoder = new TextEncoder()

const {
  filters, rows, page, pageSize, total, totalPages, loading, error, load, reset, changePage, changePageSize,
} = useList(
  experienceApi.resource,
  { keyword: '', status: '', experienceType: '' },
)
const experienceTypeMeta = {
  0: { label: '教育经历', tone: 'violet', titleLabel: '学校名称', subtitleLabel: '专业 / 学历' },
  1: { label: '工作 / 实习', tone: 'teal', titleLabel: '公司名称', subtitleLabel: '职位 / 部门' },
  2: { label: '项目经历', tone: 'amber', titleLabel: '项目名称', subtitleLabel: '担任角色 / 技术栈' },
}
const listTypeMeta = computed(() => experienceTypeMeta[filters.experienceType])
const detailId = ref('')
const dialog = ref(false)
const saving = ref(false)
const deleting = ref(false)
const uploading = ref(false)
const id = ref('')
const revision = ref('')
const initialStatus = ref(1)
const form = reactive({
  experienceType: 0,
  title: '',
  subtitle: '',
  logoUrl: '',
  content: '',
  startDate: '',
  endDate: '',
  sortOrder: 0,
  status: 1,
})
const currentTypeMeta = computed(
  () => experienceTypeMeta[form.experienceType] || experienceTypeMeta[0],
)

/**
 * 切换顶部经历类型分栏并重新加载第一页。
 * @param {number|''} type 经历类型，空串表示全部
 * @returns {void}
 */
function switchType(type) {
  filters.experienceType = type
  load(true)
}

let editController

/**
 * 取消未完成的经历详情拉取请求，防止快速切换记录时旧响应覆盖表单。
 * @returns {void}
 */
function cancelEditLoad() {
  editController?.abort()
  editController = undefined
}

onBeforeUnmount(cancelEditLoad)
onDeactivated(cancelEditLoad)

/**
 * 打开新增或编辑表单。
 * @param {Object} row 当前记录，新增时省略
 * @returns {Promise<void>}
 */
async function edit(row) {
  formError.value = ''
  if (saving.value) {
    return
  }
  // 1. 取消上次加载，新增时直接初始化表单。
  cancelEditLoad()
  if (!row) {
    id.value = ''
    revision.value = ''
    initialStatus.value = 1
    Object.assign(form, {
      experienceType: 0,
      title: '',
      subtitle: '',
      logoUrl: '',
      content: '',
      startDate: '',
      endDate: '',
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
    const result = await experienceApi.getDetail(row.experienceId, controller.signal)
    if (controller.signal.aborted) {
      return
    }
    id.value = row.experienceId
    revision.value = result.revision
    const data = result.data
    initialStatus.value = data.status
    Object.assign(form, {
      experienceType: data.experienceType,
      title: data.title,
      subtitle: data.subtitle || '',
      logoUrl: data.logoUrl || '',
      content: data.content,
      startDate: data.startDate,
      endDate: data.endDate || '',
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
 * 保存经历。
 * @returns {Promise<void>}
 */
async function save() {
  if (saving.value || uploading.value) {
    return
  }
  formError.value = ''
  if (textEncoder.encode(form.content).length > 65535 || !form.content.trim()) {
    formError.value = '经历内容不能为空，UTF-8 不能超过 65,535 字节。'
    return
  }
  if (form.endDate && form.endDate < form.startDate) {
    formError.value = '结束日期不能早于开始日期。'
    return
  }
  saving.value = true
  try {
    const body = {
      experienceType: form.experienceType,
      title: form.title,
      subtitle: nullable(form.subtitle),
      logoUrl: nullable(form.logoUrl),
      content: form.content,
      startDate: form.startDate,
      endDate: nullable(form.endDate),
      sortOrder: form.sortOrder,
    }
    if (!id.value) {
      body.status = form.status
    }
    // 1. 先保存资料，编辑时用详情版本检查并发修改。
    const saved = await experienceApi.save(id.value, body, revision.value)
    revision.value = saved.revision
    if (id.value && form.status !== initialStatus.value) {
      // 2. 状态有变化才单独更新，仅使用本次保存返回的版本。
      await syncRowStatus(experienceApi.resource, id.value, saved.revision, 'batch-status', {
        status: form.status,
      })
      initialStatus.value = form.status
    }
    dialog.value = false
    ElMessage.success('简历经历已保存')
    load()
  } catch (failure) {
    reportFormError(failure)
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
  if (deleting.value || batch.value?.busy) {
    return
  }
  deleting.value = true
  try {
    // 1. 删除前确认对象及影响范围。
    await ElMessageBox.confirm(`确认删除「${row.title}」？`, '删除简历经历', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    deleting.value = false
    return
  }
  try {
    const payload = await prepareBatch(experienceApi.resource, 'experienceId', [row])
    // 2. 确认后通过批量接口提交当前记录。
    await experienceApi.deleteBatch(payload)
    ElMessage.success('简历经历已删除')
    load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    deleting.value = false
  }
}

onMounted(load)

const batch = ref(null)
const batchTable = ref(null)
const batchActions = computed(() => {
  const actions = []
  if (can('cv:experience:update', true)) {
    actions.push(
      {
        label: '批量展示', type: 'success', ...batchStatus, body: { status: 1 },
      },
      {
        label: '批量隐藏', type: 'warning', ...batchStatus, body: { status: 0 },
      },
    )
  }
  if (can('cv:experience:delete', true)) {
    actions.push({
      label: '批量删除',
      path: 'batch-delete',
      danger: true,
    })
  }
  return actions
})
</script>

<template>
  <section>
    <div class="page-header">
      <div>
        <h1>简历经历管理</h1>
      </div>
      <el-button v-if="can('cv:experience:create', true)" type="primary" @click="edit()">
        <AdminIcon name="plus" />
        新建简历经历
      </el-button>
    </div>
    <div class="page-tabs">
      <button
        :class="{ active: filters.experienceType === '' || filters.experienceType == null }"
        @click="switchType('')"
      >
        全部经历
      </button>
      <button
        v-for="(meta, typeKey) in experienceTypeMeta"
        :key="typeKey"
        :class="{
          active:
            filters.experienceType !== '' &&
            filters.experienceType != null &&
            Number(filters.experienceType) === Number(typeKey),
        }"
        @click="switchType(Number(typeKey))"
      >
        {{ meta.label }}
      </button>
    </div>
    <el-card class="filter-card" shadow="never">
      <form class="filter-form" @submit.prevent="load(true)">
        <el-input
          v-model="filters.keyword"
          aria-label="搜索关键词"
          :placeholder="`搜索${listTypeMeta?.titleLabel ?? '经历名称'}`"
          maxlength="100"
          clearable
        />
        <el-select v-model="filters.status" aria-label="状态" placeholder="全部状态" clearable>
          <el-option label="展示中" :value="1" />
          <el-option label="已隐藏" :value="0" />
        </el-select>
        <el-button type="primary" native-type="submit">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </form>
    </el-card>
    <RequestError :message="error" @retry="load()" />
    <el-card shadow="never">
      <div class="card-heading">
        <h2>简历经历列表</h2>
        <div class="heading-actions">
          <ManualOrder
            v-if="can('cv:experience:update', true)"
            :resource="experienceApi.resource"
            :disabled="loading || !!error || batch?.busy"
            @saved="load()"
          />
          <el-button class="action-icon-button" aria-label="刷新列表" @click="load()">
            <AdminIcon name="refresh" />
          </el-button>
        </div>
      </div>
            <BatchActions
        ref="batch" :resource="experienceApi.resource" id-key="experienceId"
        :rows="rows" :table="batchTable" :actions="batchActions"
        :disabled="loading || !!error || deleting" @completed="load()"
      />
      <el-table
        ref="batchTable"
        @selection-change="batch?.select"
        v-if="!error"
        v-loading="loading || deleting || batch?.busy"
        :data="rows"
        row-key="experienceId"
        border
        stripe
        empty-text="暂无简历经历"
      >
        <el-table-column v-if="batchActions.length" type="selection" width="48" fixed="left" :selectable="batch?.selectable" />
        <el-table-column label="类型" width="120" align="center">
          <template #default="{ row }">
            <AdminBadge :tone="experienceTypeMeta[row.experienceType]?.tone">
              {{ experienceTypeMeta[row.experienceType]?.label || '未知类型' }}
            </AdminBadge>
          </template>
        </el-table-column>
        <el-table-column
          prop="title"
          :label="listTypeMeta?.titleLabel ?? '学校 / 公司 / 项目'"
          min-width="190"
          show-overflow-tooltip
        />
        <el-table-column
          :label="listTypeMeta?.subtitleLabel ?? '专业 / 职位 / 角色'"
          min-width="170"
          show-overflow-tooltip
        >
          <template #default="{ row }">{{ row.subtitle || '—' }}</template>
        </el-table-column>
        <el-table-column label="起止时间" min-width="200" align="right">
          <template #default="{ row }">{{ row.startDate || '—' }} ~ {{ row.endDate || '至今' }}</template>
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
            <RowStatusActions :row="row" :actions="batchActions" :batch="batch" :disabled="loading" />
            <el-button type="primary" v-if="can('cv:experience:update', true)" link @click="edit(row)">
              编辑
            </el-button>
            <RowMoreActions :items="[
              {
                label: '详情',
                allowed: can('cv:experience:query', true),
                run: () => detailId = row.experienceId,
                disabled: batch?.busy,
              },
              {
                label: '删除',
                allowed: can('cv:experience:delete', true),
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
    <ResourceDetail
      v-if="detailId"
      :key="detailId"
      :path="`${experienceApi.resource}/${detailId}`"
      title="简历经历详情"
      @close="detailId = ''"
    >
      <template #default="{ detail }">
        <el-descriptions-item label="经历 ID">{{ detail.experienceId }}</el-descriptions-item>
        <el-descriptions-item label="经历类型">
          <AdminBadge :tone="experienceTypeMeta[detail.experienceType]?.tone">
            {{ experienceTypeMeta[detail.experienceType]?.label || '未知类型' }}
          </AdminBadge>
        </el-descriptions-item>
        <el-descriptions-item :label="experienceTypeMeta[detail.experienceType]?.titleLabel || '名称'">
          {{ detail.title }}
        </el-descriptions-item>
        <el-descriptions-item :label="experienceTypeMeta[detail.experienceType]?.subtitleLabel || '副标题'">
          {{ detail.subtitle || '—' }}
        </el-descriptions-item>
        <el-descriptions-item label="起止时间">
          {{ detail.startDate || '—' }} ~ {{ detail.endDate || '至今' }}
        </el-descriptions-item>
        <el-descriptions-item label="Logo">
          <ImagePreview v-if="detail.logoUrl" :src="detail.logoUrl" alt="经历 Logo" />
          <span v-else class="muted-text">—</span>
        </el-descriptions-item>
        <el-descriptions-item label="经历内容">
          <MarkdownPreview v-if="detail.content" :markdown="detail.content" />
          <span v-else>—</span>
        </el-descriptions-item>
        <el-descriptions-item label="排序">{{ detail.sortOrder }}</el-descriptions-item>
        <el-descriptions-item label="展示状态"><StatusTag :value="detail.status" kind="display" /></el-descriptions-item>
        <el-descriptions-item label="创建时间">{{ formatTime(detail.createTime) }}</el-descriptions-item>
        <el-descriptions-item label="更新时间">{{ formatTime(detail.updateTime) }}</el-descriptions-item>
      </template>
    </ResourceDetail>
    <el-dialog
      v-model="dialog"
      :title="id ? '编辑简历经历' : '新建简历经历'"
      width="620px"
      :close-on-click-modal="false"
      :show-close="!saving && !uploading"
      :close-on-press-escape="!saving && !uploading"
    >
      <form class="edit-form" @submit.prevent="save">
        <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
        <label>
          经历类型
          <el-radio-group v-model="form.experienceType">
            <el-radio :value="0">教育经历</el-radio>
            <el-radio :value="1">工作 / 实习</el-radio>
            <el-radio :value="2">项目经历</el-radio>
          </el-radio-group>
        </label>
        <label>
          {{ currentTypeMeta.titleLabel }}
          <el-input v-model="form.title" type="text" maxlength="200" required />
        </label>
        <label>
          {{ currentTypeMeta.subtitleLabel }}
          <el-input v-model="form.subtitle" type="text" maxlength="200" />
        </label>
        <DisplayImageField
          usage="EXPERIENCE_LOGO"
          v-model="form.logoUrl"
          v-model:uploading="uploading"
          label="Logo 地址"
          :disabled="saving"
        />
        <label>
          Markdown 内容
          <el-input v-model="form.content" type="textarea" :rows="8" required />
        </label>
        <div class="form-row">
          <label>
            开始日期
            <el-input v-model="form.startDate" type="date" maxlength="10" required />
          </label>
          <label>
            结束日期（留空为至今）
            <el-input v-model="form.endDate" type="date" maxlength="10" />
          </label>
        </div>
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
          展示经历
          <el-switch
            v-model="form.status"
            :active-value="1"
            :inactive-value="0"
            :disabled="saving || (Boolean(id) && !can('cv:experience:update', true))"
          />
        </label>
        <div class="dialog-actions">
          <el-button :disabled="saving || uploading" @click="dialog = false">取消</el-button>
          <el-button type="primary" native-type="submit" :loading="saving" :disabled="uploading">保存简历经历</el-button>
        </div>
      </form>
    </el-dialog>
  </section>
</template>
