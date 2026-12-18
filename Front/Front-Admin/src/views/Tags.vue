<script setup>
import { useFormError } from '@/composables/useFormError.js'
import { useDialogRequest } from '@/composables/useLatestRequest.js'
import * as tagApi from '@/api/tag.js'
import ResourceDetail from '@/components/common/ResourceDetail.vue'
import { onMounted, reactive, ref, computed } from 'vue'
import { prepareBatch } from '@/utils/batch.js'
import { can } from '@/stores/session.js'
import { formatTime } from '@/utils/format.js'
import { useList } from '@/composables/useList.js'
import ListPager from '@/components/common/ListPager.vue'
import RequestError from '@/components/common/RequestError.vue'
import BatchActions from '@/components/table/BatchActions.vue'
import AdminIcon from '@/components/common/AdminIcon.vue'

const { formError, reportFormError } = useFormError()

const {
  filters, rows, page, pageSize, total, totalPages, loading, error, load, reset, changePage, changePageSize,
} = useList(
  tagApi.resource,
  { keyword: '' },
)
const detailId = ref('')
const dialog = ref(false)
const saving = ref(false)
const deleting = ref(false)
const id = ref('')
const revision = ref('')
const form = reactive({ tagName: '', slug: '' })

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
    Object.assign(form, { tagName: '', slug: '' })
    dialog.value = true
    return
  }
  return dialogRequest.run(
    (signal) => tagApi.getDetail(row.tagId, signal),
    (result) => {
      id.value = row.tagId
      revision.value = result.revision
      Object.assign(form, { tagName: result.data.tagName, slug: result.data.slug })
      dialog.value = true
    }
  )
}

/**
 * 保存文章标签。
 * @returns {Promise<void>}
 */
async function save() {
  if (saving.value) {
    return
  }
  formError.value = ''
  saving.value = true
  try {
    await tagApi.save(id.value, { tagName: form.tagName, slug: form.slug }, revision.value)
    dialog.value = false
    ElMessage.success('标签已保存')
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
    await ElMessageBox.confirm(
      `删除标签「${row.tagName}」及文章关联？文章内容会保留。`,
      '删除标签',
      { confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    deleting.value = false
    return
  }
  try {
    const payload = await prepareBatch(tagApi.resource, 'tagId', [row])
    // 2. 确认后通过批量接口提交当前记录。
    await tagApi.deleteBatch(payload)
    ElMessage.success('标签已删除')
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
  if (can('blog:tag:delete')) {
    actions.push({
      label: '批量删除',
      path: 'batch-delete',
      danger: true,
      warning: '同时移除文章中的标签关联，文章保留。',
    })
  }
  return actions
})
</script>

<template>
  <section>
    <div class="page-header">
      <div>
        <h1>标签管理</h1>
      </div>
      <el-button v-if="can('blog:tag:create')" type="primary" @click="edit()">
        <AdminIcon name="plus" />
        新建标签
      </el-button>
    </div>
    <el-card class="filter-card" shadow="never">
      <form class="filter-form" @submit.prevent="load(true)">
        <el-input
          v-model="filters.keyword"
          aria-label="标签关键词"
          placeholder="搜索标签名称"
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
        <h2>标签列表</h2>
        <el-button class="action-icon-button" aria-label="刷新列表" @click="load()">
          <AdminIcon name="refresh" />
        </el-button>
      </div>
            <BatchActions
        ref="batch" :resource="tagApi.resource" id-key="tagId"
        :rows="rows" :table="batchTable" :actions="batchActions"
        :disabled="loading || !!error || deleting" @completed="load()"
      />
      <el-table
        ref="batchTable"
        @selection-change="batch?.select"
        v-if="!error"
        v-loading="loading || deleting || batch?.busy"
        :data="rows"
        row-key="tagId"
        border
        stripe
        empty-text="暂无标签"
      >
        <el-table-column v-if="batchActions.length" type="selection" width="48" fixed="left" :selectable="batch?.selectable" />
        <el-table-column label="标签名称" min-width="200">
          <template #default="{ row }">
            <span class="plain-tag"># {{ row.tagName }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="slug" label="URL 标识" min-width="180" />
        <el-table-column label="更新时间" min-width="180" align="right">
          <template #default="{ row }">{{ formatTime(row.updateTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" align="right" width="200">
          <template #default="{ row }">
            <el-button
              v-if="can('blog:tag:query')"
              type="primary"
              link
              :disabled="batch?.busy"
              @click="detailId = row.tagId"
            >详情</el-button>
            <el-button type="primary" v-if="can('blog:tag:update')" link @click="edit(row)">编辑</el-button>
            <el-button type="danger" v-if="can('blog:tag:delete')" link @click="remove(row)">删除</el-button>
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
      :path="`${tagApi.resource}/${detailId}`"
      title="标签详情"
      @close="detailId = ''"
    >
      <template #default="{ detail }">
        <el-descriptions-item label="标签 ID">{{ detail.tagId }}</el-descriptions-item>
        <el-descriptions-item label="标签名称">{{ detail.tagName }}</el-descriptions-item>
        <el-descriptions-item label="URL 标识">{{ detail.slug }}</el-descriptions-item>
        <el-descriptions-item label="创建时间">{{ formatTime(detail.createTime) }}</el-descriptions-item>
        <el-descriptions-item label="更新时间">{{ formatTime(detail.updateTime) }}</el-descriptions-item>
      </template>
    </ResourceDetail>
    <el-dialog
      v-model="dialog"
      :title="id ? '编辑标签' : '新建标签'"
      width="500px"
      :close-on-click-modal="false"
      :show-close="!saving"
      :close-on-press-escape="!saving"
    >
      <form class="edit-form" @submit.prevent="save">
        <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
        <label>
          标签名称
          <el-input v-model="form.tagName" required maxlength="64" />
        </label>
        <label>
          URL 标识
          <el-input
            v-model="form.slug"
            required
            maxlength="100"
            pattern="[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*"
          />
        </label>
        <div class="dialog-actions">
          <el-button :disabled="saving" @click="dialog = false">取消</el-button>
          <el-button type="primary" native-type="submit" :loading="saving">保存标签</el-button>
        </div>
      </form>
    </el-dialog>
  </section>
</template>
