<script setup>
import { useFormError } from '@/composables/useFormError.js'
import { useDialogRequest } from '@/composables/useLatestRequest.js'
import * as skillApi from '@/api/skill.js'
import { Cpu } from '@element-plus/icons-vue'
import DisplayImageField from '@/components/form/DisplayImageField.vue'
import ImagePreview from '@/components/media/ImagePreview.vue'
import { imagePreviewSource } from '@/utils/imagePreviewSource.mjs'
import { onMounted, reactive, ref, computed } from 'vue'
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

const { formError, reportFormError } = useFormError()

const {
  filters, rows, page, pageSize, total, totalPages, loading, error, load, reset, changePage, changePageSize,
} = useList(
  skillApi.resource,
  { keyword: '', status: '' },
)
const dialog = ref(false)
const saving = ref(false)
const deleting = ref(false)
const uploading = ref(false)
const id = ref('')
const revision = ref('')
const initialStatus = ref(1)
const form = reactive({ name: '', description: '', icon: '', sortOrder: 0, status: 1 })

const dialogRequest = useDialogRequest()

/**
 * 打开新增或编辑表单。
 * @param {Object} row 当前记录，新增时省略
 * @returns {Promise<void>}
 */
function edit(row) {
  formError.value = ''
  if (saving.value) {
    return
  }
  if (!row) {
    dialogRequest.cancel()
    id.value = ''
    revision.value = ''
    initialStatus.value = 1
    Object.assign(form, { name: '', description: '', icon: '', sortOrder: 0, status: 1 })
    dialog.value = true
    return
  }
  return dialogRequest.run(
    (signal) => skillApi.getDetail(row.skillId, signal),
    (result) => {
      id.value = row.skillId
      revision.value = result.revision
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
 * 保存技能。
 * @returns {Promise<void>}
 */
async function save() {
  if (saving.value || uploading.value) {
    return
  }
  formError.value = ''

  saving.value = true
  try {
    const body = {
      name: form.name,
      description: nullable(form.description),
      icon: nullable(form.icon),
      sortOrder: form.sortOrder,
    }
    if (!id.value) {
      body.status = form.status
    }
    // 1. 先保存资料，编辑时用详情版本检查并发修改。
    const saved = await skillApi.save(id.value, body, revision.value)
    revision.value = saved.revision
    if (id.value && form.status !== initialStatus.value) {
      // 2. 状态有变化才单独更新，仅使用本次保存返回的版本。
      await syncRowStatus(skillApi.resource, id.value, saved.revision, 'batch-status', {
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
    await ElMessageBox.confirm(`确认删除「${row.name}」？`, '删除简历技能', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    deleting.value = false
    return
  }
  try {
    const payload = await prepareBatch(skillApi.resource, 'skillId', [row])
    // 2. 确认后通过批量接口提交当前记录。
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
