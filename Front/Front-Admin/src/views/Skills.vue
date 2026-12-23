<script setup>
/**
 * 简历技能管理页面 - 提供后台简历专业技能项的展示与维护界面
 * 支持按展示状态分栏和关键词筛选，提供技能图标上传或图标键配置、新建/编辑弹窗、手动拖拽排序以及批量展示/隐藏/删除操作。
 */
import { nullable, useFormError } from '@/utils/form.js'
import { useDialogRequest, useList } from '@/composables/useList.js'
import { skillApi } from '@/api/resource.js'
import { Cpu } from '@element-plus/icons-vue'
import DisplayImageField from '@/components/form/DisplayImageField.vue'
import ImagePreview from '@/components/media/ImagePreview.vue'
import { imagePreviewSource } from '@/utils/markdown.js'
import { onMounted, reactive, ref, computed } from 'vue'
import { prepareBatch, syncRowStatus, batchStatus } from '@/utils/batch.js'
import { can } from '@/stores/session.js'
import { formatTime } from '@/utils/format.js'
import ListPager from '@/components/common/ListPager.vue'
import RequestError from '@/components/common/RequestError.vue'
import BatchActions from '@/components/table/BatchActions.vue'
import ManualOrder from '@/components/table/ManualOrder.vue'
import RowStatusActions from '@/components/table/RowStatusActions.vue'
import StatusTag from '@/components/common/StatusTag.vue'
import AdminIcon from '@/components/common/AdminIcon.vue'

// 表单错误提示与技能分页列表状态
const { formError, reportFormError } = useFormError()
const {
  filters, rows, page, pageSize, total, totalPages, loading, error, load, reset, changePage, changePageSize,
} = useList(
  skillApi.resource,
  { keyword: '', status: '' },
)

// 编辑弹窗状态、提交/删除/上传锁及技能表单数据
const dialog = ref(false)
const saving = ref(false)
const deleting = ref(false)
const uploading = ref(false)
const id = ref('')
const initialStatus = ref(1)
const form = reactive({ name: '', description: '', icon: '', sortOrder: 0, status: 1 })
const dialogRequest = useDialogRequest()

/**
 * 打开新建或编辑简历技能弹窗
 * 新增时初始化空白表单；编辑时查询技能最新详情并回填表单与原始状态。
 *
 * @param {Object} [row] 待编辑的技能行记录，新建时不传
 * @returns {Promise<void>|undefined} 编辑模式返回详情加载 Promise，新建模式无返回值
 */
function edit(row) {
  formError.value = ''
  if (saving.value) {
    return
  }
  // 1. 新建技能：取消残留请求并重置默认字段
  if (!row) {
    dialogRequest.cancel()
    id.value = ''
    initialStatus.value = 1
    Object.assign(form, { name: '', description: '', icon: '', sortOrder: 0, status: 1 })
    dialog.value = true
    return
  }
  // 2. 编辑技能：拉取最新详情后回填表单和初始展示状态
  return dialogRequest.run(
    (signal) => skillApi.getDetail(row.skillId, signal),
    (result) => {
      id.value = row.skillId
      const data = result.data
      initialStatus.value = data.status
      Object.assign(form, {
        name: data.name,
        description: data.description || '',
        icon: data.icon || '',
        sortOrder: data.sortOrder,
        status: data.status,
      })
      dialog.value = true
    }
  )
}

/**
 * 提交保存简历技能资料
 * 新建时随资料提交初始状态；编辑时仅在展示状态发生变化后单独同步状态。
 *
 * @returns {Promise<void>} 保存完成后的 Promise
 */
async function save() {
  if (saving.value || uploading.value) {
    return
  }
  formError.value = ''

  saving.value = true
  try {
    // 1. 组装基础字段并提交保存（新建时携带展示状态）
    const body = {
      name: form.name,
      description: nullable(form.description),
      icon: nullable(form.icon),
      sortOrder: form.sortOrder,
    }
    if (!id.value) {
      body.status = form.status
    }
    await skillApi.save(id.value, body)
    // 2. 编辑模式下如状态变更则单独更新状态
    if (id.value && form.status !== initialStatus.value) {
      await syncRowStatus(skillApi.resource, id.value, 'batch-status', {
        status: form.status,
      })
      initialStatus.value = form.status
    }
    dialog.value = false
    ElMessage.success('简历技能已保存')
    load()
  } catch (failure) {
    reportFormError(failure)
  } finally {
    saving.value = false
  }
}

/**
 * 二次确认后删除单条简历技能记录
 *
 * @param {Object} row 当前技能行记录
 * @returns {Promise<void>} 删除完成后的 Promise
 */
async function remove(row) {
  if (deleting.value || batch.value?.busy) {
    return
  }
  deleting.value = true
  try {
    // 1. 删除前弹窗确认技能名称
    await ElMessageBox.confirm(`确认删除「${row.name}」？`, '删除简历技能', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    deleting.value = false
    return
  }
  try {
    // 2. 确认后调用批量删除接口清理记录并刷新列表
    const payload = prepareBatch('skillId', [row])
    await skillApi.deleteBatch(payload)
    ElMessage.success('简历技能已删除')
    load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    deleting.value = false
  }
}

onMounted(load)

/**
 * 切换顶部展示状态分栏并重置到第一页重新查询
 *
 * @param {number|''} status 状态筛选值，空字符串表示全部技能
 * @returns {void}
 */
function switchStatus(status) {
  filters.status = status
  load(true)
}

// 批量操作组件、表格引用及按权限生成的批量展示/隐藏/删除配置
const batch = ref(null)
const batchTable = ref(null)
const batchActions = computed(() => {
  const actions = []
  if (can('cv:skill:update', true)) {
    actions.push(
      { label: '批量展示', type: 'success', ...batchStatus, body: { status: 1 } },
      { label: '批量隐藏', type: 'warning', ...batchStatus, body: { status: 0 } },
    )
  }
  if (can('cv:skill:delete', true)) {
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
        <h1>简历技能管理</h1>
      </div>
      <el-button v-if="can('cv:skill:create', true)" type="primary" @click="edit()">
        <AdminIcon name="plus" />
        新建简历技能
      </el-button>
    </div>
    <div class="page-tabs">
      <button
        v-for="tab in [
          { value: '', label: '全部技能' },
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
          placeholder="搜索技能名称"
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
        <h2>简历技能列表</h2>
        <div class="heading-actions">
          <ManualOrder
            v-if="can('cv:skill:update', true)"
            :resource="skillApi.resource"
            :disabled="loading || !!error || batch?.busy"
            @saved="load()"
          />
          <el-button class="action-icon-button" aria-label="刷新列表" @click="load()">
            <AdminIcon name="refresh" />
          </el-button>
        </div>
      </div>
            <BatchActions
        ref="batch" :resource="skillApi.resource" id-key="skillId"
        :rows="rows" :table="batchTable" :actions="batchActions"
        :disabled="loading || !!error || deleting" @completed="load()"
      />
      <el-table
        ref="batchTable"
        @selection-change="batch?.select"
        v-if="!error"
        v-loading="loading || deleting || batch?.busy"
        :data="rows"
        row-key="skillId"
        border
        stripe
        empty-text="暂无简历技能"
      >
        <el-table-column v-if="batchActions.length" type="selection" width="48" fixed="left" :selectable="batch?.selectable" />
        <el-table-column label="图标" width="110" align="center">
          <template #default="{ row }">
            <ImagePreview
              v-if="imagePreviewSource(row.icon)"
              :src="row.icon"
              :alt="row.name"
              compact
            />
            <span v-else class="muted-text">{{ row.icon?.trim() || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="name" label="技能名称" min-width="150" show-overflow-tooltip />
        <el-table-column label="技能描述" min-width="260" show-overflow-tooltip>
          <template #default="{ row }">{{ row.description || '—' }}</template>
        </el-table-column>
        <el-table-column prop="sortOrder" label="排序" width="80" align="right" />
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }"><StatusTag :value="row.status" kind="display" /></template>
        </el-table-column>
        <el-table-column label="更新时间" width="180" align="right">
          <template #default="{ row }">{{ formatTime(row.updateTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" align="right" width="240" fixed="right">
          <template #default="{ row }">
            <RowStatusActions :row="row" :actions="batchActions" :batch="batch" :disabled="loading" />
            <el-button type="primary" v-if="can('cv:skill:update', true)" link @click="edit(row)">编辑</el-button>
            <el-button type="danger" v-if="can('cv:skill:delete', true)" link @click="remove(row)">
              删除
            </el-button>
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
      :title="id ? '编辑简历技能' : '新建简历技能'"
      width="620px"
      :close-on-click-modal="false"
      :show-close="!saving && !uploading"
      :close-on-press-escape="!saving && !uploading"
    >
      <form class="edit-form" @submit.prevent="save">
        <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
        <label>
          技能名称
          <el-input v-model="form.name" type="text" maxlength="64" required />
        </label>
        <label>
          技能描述
          <el-input v-model="form.description" type="textarea" :rows="4" maxlength="500" />
        </label>
        <DisplayImageField
          usage="ICON"
          :fallback-icon="Cpu"
          v-model="form.icon"
          v-model:uploading="uploading"
          label="图标键或图片地址"
          type="text"
          :disabled="saving"
        />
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
          展示技能
          <el-switch
            v-model="form.status"
            :active-value="1"
            :inactive-value="0"
            :disabled="saving || (Boolean(id) && !can('cv:skill:update', true))"
          />
        </label>
        <div class="dialog-actions">
          <el-button :disabled="saving || uploading" @click="dialog = false">取消</el-button>
          <el-button type="primary" native-type="submit" :loading="saving" :disabled="uploading">保存简历技能</el-button>
        </div>
      </form>
    </el-dialog>
  </section>
</template>
