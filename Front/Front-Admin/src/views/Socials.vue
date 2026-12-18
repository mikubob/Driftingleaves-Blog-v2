<script setup>
import { useFormError } from '@/composables/useFormError.js'
import { useDialogRequest } from '@/composables/useLatestRequest.js'
import * as socialApi from '@/api/social.js'
import { ChatDotRound } from '@element-plus/icons-vue'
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
  socialApi.resource,
  { keyword: '', status: '' },
)
const dialog = ref(false)
const saving = ref(false)
const deleting = ref(false)
const uploading = ref(false)
const id = ref('')
const revision = ref('')
const initialStatus = ref(1)
const form = reactive({ name: '', icon: '', url: '', sortOrder: 0, status: 1 })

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
    Object.assign(form, { name: '', icon: '', url: '', sortOrder: 0, status: 1 })
    dialog.value = true
    return
  }
  return dialogRequest.run(
    (signal) => socialApi.getDetail(row.socialId, signal),
    (result) => {
      id.value = row.socialId
      revision.value = result.revision
      const data = result.data
      initialStatus.value = data.status
      Object.assign(form, {
        name: data.name,
        icon: data.icon || '',
        url: data.url,
        sortOrder: data.sortOrder,
        status: data.status,
      })
      dialog.value = true
    }
  )
}

/**
 * 保存社交账号。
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
      icon: nullable(form.icon),
      url: form.url,
      sortOrder: form.sortOrder,
    }
    if (!id.value) {
      body.status = form.status
    }
    // 1. 先保存资料，编辑时用详情版本检查并发修改。
    const saved = await socialApi.save(id.value, body, revision.value)
    revision.value = saved.revision
    if (id.value && form.status !== initialStatus.value) {
      // 2. 状态有变化才单独更新，仅使用本次保存返回的版本。
      await syncRowStatus(socialApi.resource, id.value, saved.revision, 'batch-status', {
        status: form.status,
      })
      initialStatus.value = form.status
    }
    dialog.value = false
    ElMessage.success('社交链接已保存')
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
    await ElMessageBox.confirm(`确认删除「${row.name}」？`, '删除社交链接', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    deleting.value = false
    return
  }
  try {
    const payload = await prepareBatch(socialApi.resource, 'socialId', [row])
    // 2. 确认后通过批量接口提交当前记录。
    await socialApi.deleteBatch(payload)
    ElMessage.success('社交链接已删除')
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
  if (can('home:social:update', true)) {
    actions.push(
      { label: '批量展示', type: 'success', ...batchStatus, body: { status: 1 } },
      { label: '批量隐藏', type: 'warning', ...batchStatus, body: { status: 0 } },
    )
  }
  if (can('home:social:delete', true)) {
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
        <h1>社交链接管理</h1>
      </div>
      <el-button v-if="can('home:social:create', true)" type="primary" @click="edit()">
        <AdminIcon name="plus" />
        新建社交链接
      </el-button>
    </div>
    <div class="page-tabs">
      <button
        v-for="tab in [
          { value: '', label: '全部链接' },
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
          placeholder="搜索平台名称"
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
        <h2>社交链接列表</h2>
        <div class="heading-actions">
          <ManualOrder
            v-if="can('home:social:update', true)"
            :resource="socialApi.resource"
            :disabled="loading || !!error || batch?.busy"
            @saved="load()"
          />
          <el-button class="action-icon-button" aria-label="刷新列表" @click="load()">
            <AdminIcon name="refresh" />
          </el-button>
        </div>
      </div>
            <BatchActions
        ref="batch" :resource="socialApi.resource" id-key="socialId"
        :rows="rows" :table="batchTable" :actions="batchActions"
        :disabled="loading || !!error || deleting" @completed="load()"
      />
      <el-table
        ref="batchTable"
        @selection-change="batch?.select"
        v-if="!error"
        v-loading="loading || deleting || batch?.busy"
        :data="rows"
        row-key="socialId"
        border
        stripe
        empty-text="暂无社交链接"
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
        <el-table-column prop="name" label="平台名称" min-width="150" show-overflow-tooltip />
        <el-table-column prop="url" label="链接地址" min-width="260" show-overflow-tooltip />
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
            <el-button type="primary" v-if="can('home:social:update', true)" link @click="edit(row)">
              编辑
            </el-button>
            <el-button type="danger" v-if="can('home:social:delete', true)" link @click="remove(row)">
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
      :title="id ? '编辑社交链接' : '新建社交链接'"
      width="620px"
      :close-on-click-modal="false"
      :show-close="!saving && !uploading"
      :close-on-press-escape="!saving && !uploading"
    >
      <form class="edit-form" @submit.prevent="save">
        <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
        <label>
          平台名称
          <el-input v-model="form.name" type="text" maxlength="64" required />
        </label>
        <label>
          链接地址（HTTP / HTTPS / mailto）
          <el-input v-model="form.url" type="text" maxlength="2048" required />
        </label>
        <DisplayImageField
          usage="ICON"
          :fallback-icon="ChatDotRound"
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
          展示链接
          <el-switch
            v-model="form.status"
            :active-value="1"
            :inactive-value="0"
            :disabled="saving || (Boolean(id) && !can('home:social:update', true))"
          />
        </label>
        <div class="dialog-actions">
          <el-button :disabled="saving || uploading" @click="dialog = false">取消</el-button>
          <el-button type="primary" native-type="submit" :loading="saving" :disabled="uploading">保存社交链接</el-button>
        </div>
      </form>
    </el-dialog>
  </section>
</template>
