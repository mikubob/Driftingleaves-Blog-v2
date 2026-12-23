<script setup>
/**
 * 简历经历管理页面 - 提供后台教育、工作/实习与项目经历的展示与维护界面
 * 支持按经历类型分栏、关键词和展示状态筛选，提供 Markdown 内容详情预览、新建/编辑弹窗、手动排序以及批量展示/隐藏/删除功能。
 */
import { nullable, useFormError } from '@/utils/form.js'
import { experienceApi } from '@/api/resource.js'
import RowMoreActions from '@/components/table/RowMoreActions.vue'
import DisplayImageField from '@/components/form/DisplayImageField.vue'
import ImagePreview from '@/components/media/ImagePreview.vue'
import ResourceDetail from '@/components/common/ResourceDetail.vue'
import { computed, defineAsyncComponent, onMounted, reactive, ref } from 'vue'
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
import AdminBadge from '@/components/common/AdminBadge.vue'
import AdminIcon from '@/components/common/AdminIcon.vue'

// 表单错误提示、异步 Markdown 预览组件与 UTF-8 字节编码器
const { formError, reportFormError } = useFormError()
const MarkdownPreview = defineAsyncComponent(() => import('@/components/media/MarkdownPreview.vue'))
const textEncoder = new TextEncoder()

// 简历经历分页列表状态
const {
  filters, rows, page, pageSize, total, totalPages, loading, error, load, reset, changePage, changePageSize,
} = useList(
  experienceApi.resource,
  { keyword: '', status: '', experienceType: '' },
)

// 不同经历类型对应的标签文案、徽标色调与表单字段标题元信息
const experienceTypeMeta = {
  0: { label: '教育经历', tone: 'violet', titleLabel: '学校名称', subtitleLabel: '专业 / 学历' },
  1: { label: '工作 / 实习', tone: 'teal', titleLabel: '公司名称', subtitleLabel: '职位 / 部门' },
  2: { label: '项目经历', tone: 'amber', titleLabel: '项目名称', subtitleLabel: '担任角色 / 技术栈' },
}

// 当前列表筛选分栏对应的字段元信息
const listTypeMeta = computed(() => experienceTypeMeta[filters.experienceType])

// 详情抽屉、编辑弹窗、提交/删除/上传状态与表单模型
const detailId = ref('')
const dialog = ref(false)
const saving = ref(false)
const deleting = ref(false)
const uploading = ref(false)
const id = ref('')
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

// 当前弹窗选中经历类型对应的字段标签元信息
const currentTypeMeta = computed(
  () => experienceTypeMeta[form.experienceType] || experienceTypeMeta[0],
)

/**
 * 切换顶部经历类型分栏并重置到第一页重新加载
 *
 * @param {number|''} type 经历类型值，空字符串表示全部经历
 * @returns {void}
 */
function switchType(type) {
  filters.experienceType = type
  load(true)
}

// 弹窗详情请求控制器，防止快速切换编辑行时旧响应覆盖表单
const dialogRequest = useDialogRequest()

/**
 * 打开新建或编辑简历经历弹窗
 * 新增时初始化默认表单；编辑时按 ID 拉取最新详情后回填表单与原始展示状态。
 *
 * @param {Object} [row] 待编辑的简历经历行记录，新建时不传
 * @returns {Promise<void>|undefined} 编辑模式返回详情加载 Promise，新建模式无返回值
 */
function edit(row) {
  formError.value = ''
  if (saving.value) {
    return
  }
  // 1. 取消可能未完成的详情请求，新建时直接重置表单字段
  if (!row) {
    dialogRequest.cancel()
    id.value = ''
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
  // 2. 编辑时查询最新详情并回填表单，忽略已取消的旧请求响应
  return dialogRequest.run(
    (signal) => experienceApi.getDetail(row.experienceId, signal),
    (result) => {
      id.value = row.experienceId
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
    },
  )
}

/**
 * 校验并保存简历经历资料
 * 校验 Markdown 内容大小和起止日期顺序；编辑时仅在展示状态发生变化后单独同步状态。
 *
 * @returns {Promise<void>} 保存完成后的 Promise
 */
async function save() {
  // 1. 校验互斥状态、正文 UTF-8 字节上限及起止日期顺序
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
    // 2. 组装提交体并保存基础资料（新建时随资料携带初始展示状态）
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
    await experienceApi.save(id.value, body)
    // 3. 编辑模式下如状态变动则单独调用状态更新接口
    if (id.value && form.status !== initialStatus.value) {
      await syncRowStatus(experienceApi.resource, id.value, 'batch-status', {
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
 * 二次确认后删除单条简历经历记录
 *
 * @param {Object} row 当前经历行记录
 * @returns {Promise<void>} 删除完成后的 Promise
 */
async function remove(row) {
  if (deleting.value || batch.value?.busy) {
    return
  }
  deleting.value = true
  try {
    // 1. 删除前弹出确认框明确目标经历名称
    await ElMessageBox.confirm(`确认删除「${row.title}」？`, '删除简历经历', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    deleting.value = false
    return
  }
  try {
    // 2. 确认后调用批量删除接口清理单条记录并刷新列表
    const payload = prepareBatch('experienceId', [row])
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

// 批量操作组件、表格引用及按权限生成的批量操作配置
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
