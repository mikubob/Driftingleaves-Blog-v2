<script setup>
import { useFormError } from '@/composables/useFormError.js'
import { useLatestRequest } from '@/composables/useLatestRequest.js'
import * as linkApi from '@/api/link.js'
import * as userApi from '@/api/user.js'
import RowMoreActions from '@/components/table/RowMoreActions.vue'
import ResourceDetail from '@/components/common/ResourceDetail.vue'
import UserDetail from '@/components/table/UserDetail.vue'
import ImagePreview from '@/components/media/ImagePreview.vue'
import DisplayImageField from '@/components/form/DisplayImageField.vue'
import { onBeforeUnmount, onDeactivated, onMounted, reactive, ref, computed } from 'vue'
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

const {
  filters, rows, page, pageSize, total, totalPages, loading, error, load, reset, changePage, changePageSize,
} = useList(
  linkApi.resource,
  { keyword: '', status: '', source: '', applicantId: '' },
)
const detailId = ref('')
const detailUserId = ref('')
const dialog = ref(false)
const saving = ref(false)
const deleting = ref(false)
const uploading = ref(false)
const id = ref('')
const revision = ref('')
const initialStatus = ref(0)
const users = ref(null)
const { run: queryUsers, loading: loadingUsers, error: usersError } = useLatestRequest()
const currentApplicant = ref(null)
const form = reactive({
  linkName: '',
  url: '',
  avatar: '',
  description: '',
  sortOrder: 0,
  status: 0,
  applicantId: '',
})

/**
 * 加载用户选项。
 * @returns {Promise<void>}
 */
function loadUsers() {
  if (!can('sys:user:query')) {
    return
  }
  users.value = null
  return queryUsers(userApi.getOptionsList, (options) => {
    users.value = options
  })
}

let editController

/**
 * 取消未完成的友链详情拉取请求，防止快速切换记录时旧响应覆盖表单。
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
    currentApplicant.value = null
    initialStatus.value = 0
    Object.assign(form, {
      linkName: '',
      url: '',
      avatar: '',
      description: '',
      sortOrder: 0,
      status: 0,
      applicantId: '',
    })
    dialog.value = true
    loadUsers()
    return
  }
  // 2. 编辑时只回填当前请求的详情和版本，忽略已取消的响应。
  const controller = new AbortController()
  editController = controller
  try {
    const result = await linkApi.getDetail(row.linkId, controller.signal)
    if (controller.signal.aborted) {
      return
    }
    id.value = row.linkId
    revision.value = result.revision
    const data = result.data
    currentApplicant.value = data.applicant
    initialStatus.value = data.status
    Object.assign(form, {
      linkName: data.linkName,
      url: data.url,
      avatar: data.avatar || '',
      description: data.description || '',
      sortOrder: data.sortOrder,
      status: data.status,
      applicantId: data.applicant?.userId || '',
    })
    dialog.value = true
    loadUsers()
  } catch (failure) {
    if (failure?.name === 'AbortError' || controller.signal.aborted) {
      return
    }
    ElMessage.error(failure.message)
  }
}

/**
 * 保存友链。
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
      linkName: form.linkName,
      url: form.url,
      avatar: nullable(form.avatar),
      description: nullable(form.description),
      sortOrder: form.sortOrder,
      applicantId: form.applicantId || null,
    }
    if (!id.value) {
      body.status = form.status
    }
    // 1. 先保存资料，编辑时用详情版本检查并发修改。
    const saved = await linkApi.save(id.value, body, revision.value)
    revision.value = saved.revision
    if (id.value && form.status !== initialStatus.value) {
      // 2. 状态有变化才单独更新，仅使用本次保存返回的版本。
      await syncRowStatus(linkApi.resource, id.value, saved.revision, 'batch-status', {
        status: form.status,
      })
      initialStatus.value = form.status
    }
    dialog.value = false
    ElMessage.success('友链已保存')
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
    await ElMessageBox.confirm(`确认删除「${row.linkName}」？`, '删除友链', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    deleting.value = false
    return
  }
  try {
    const payload = await prepareBatch(linkApi.resource, 'linkId', [row])
    // 2. 确认后通过批量接口提交当前记录。
    await linkApi.deleteBatch(payload)
    ElMessage.success('友链已删除')
    load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    deleting.value = false
  }
}

onMounted(load)

/**
 * 切换顶部状态分栏并立即查询第一页。
 * @param {number|''} status 状态筛选值，空串表示全部
 * @returns {void}
 */
function switchStatus(status) {
  filters.status = status
  load(true)
}

const sourceLabels = {
  APPLICATION: '博客申请',
  ADMIN: '后台创建',
}

const sourceTones = {
  APPLICATION: 'blue',
  ADMIN: 'teal',
}

/**
 * 格式化友链来源名称。
 * @param {string} source 第三方平台标识
 * @returns {string} 来源名称
 */
function sourceLabel(source) {
  return sourceLabels[source] || '未知来源'
}

const batch = ref(null)
const batchTable = ref(null)
const batchActions = computed(() => {
  const actions = []
  if (can('blog:link:update')) {
    actions.push(
      {
        label: '批量通过', type: 'success', ...batchStatus, body: { status: 1 },
      },
      {
        label: '批量下架', type: 'warning', ...batchStatus, body: { status: 2 },
      },
      {
        label: '批量设为待审', ...batchStatus, body: { status: 0 },
      },
    )
  }
  if (can('blog:link:delete')) {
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
        <h1>友链管理</h1>
      </div>
      <el-button v-if="can('blog:link:create')" type="primary" @click="edit()">
        <AdminIcon name="plus" />
        新建友链
      </el-button>
    </div>
    <div class="page-tabs">
      <button
        v-for="tab in [
          { value: '', label: '全部友链' },
          { value: 1, label: '展示中' },
          { value: 0, label: '待审核' },
          { value: 2, label: '已下架' },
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
          placeholder="搜索站点名称或网址"
          maxlength="100"
          clearable
        />
        <el-select v-model="filters.source" aria-label="友链来源" placeholder="全部来源" clearable>
          <el-option label="博客申请" value="APPLICATION" />
          <el-option label="后台创建" value="ADMIN" />
        </el-select>
        <el-input
          v-model.trim="filters.applicantId"
          aria-label="申请人 ID"
          placeholder="申请人 ID"
          pattern="[1-9][0-9]{0,18}"
          clearable
        />
        <el-button type="primary" native-type="submit">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </form>
    </el-card>
    <RequestError :message="error" @retry="load()" />
    <el-card shadow="never">
      <div class="card-heading">
        <h2>友链列表</h2>
        <div class="heading-actions">
          <ManualOrder
            v-if="can('blog:link:update')"
            :resource="linkApi.resource"
            :disabled="loading || !!error || batch?.busy"
            @saved="load()"
          />
          <el-button class="action-icon-button" aria-label="刷新列表" @click="load()">
            <AdminIcon name="refresh" />
          </el-button>
        </div>
      </div>
            <BatchActions
        ref="batch" :resource="linkApi.resource" id-key="linkId"
        :rows="rows" :table="batchTable" :actions="batchActions"
        :disabled="loading || !!error || deleting" @completed="load()"
      />
      <el-table
        ref="batchTable"
        @selection-change="batch?.select"
        v-if="!error"
        v-loading="loading || deleting || batch?.busy"
        :data="rows"
        row-key="linkId"
        border
        stripe
        empty-text="暂无友链"
      >
        <el-table-column v-if="batchActions.length" type="selection" width="48" fixed="left" :selectable="batch?.selectable" />
        <el-table-column prop="linkName" label="站点名称" min-width="160" show-overflow-tooltip />
        <el-table-column prop="url" label="站点地址" min-width="220" show-overflow-tooltip />
        <el-table-column label="来源" width="110" align="center">
          <template #default="{ row }">
            <AdminBadge :tone="sourceTones[row.source]">
              {{ sourceLabel(row.source) }}
            </AdminBadge>
          </template>
        </el-table-column>
        <el-table-column label="申请人" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">
            <el-button
              v-if="row.applicant && can('sys:user:query')"
              type="primary"
              link
              @click="detailUserId = row.applicant.userId"
            >{{ row.applicant.nickname }}（{{ row.applicant.userId }}）</el-button>
            <span v-else-if="row.applicant">{{ row.applicant.nickname }}（{{ row.applicant.userId }}）</span>
            <span v-else>—</span>
          </template>
        </el-table-column>
        <el-table-column label="介绍" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">{{ row.description || '—' }}</template>
        </el-table-column>
        <el-table-column prop="sortOrder" label="排序" width="80" align="right" />
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }"><StatusTag :value="row.status" kind="link" /></template>
        </el-table-column>
        <el-table-column label="更新时间" width="180" align="right">
          <template #default="{ row }">{{ formatTime(row.updateTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" align="right" width="340" fixed="right">
          <template #default="{ row }">
            <RowStatusActions :row="row" :actions="batchActions" :batch="batch" :disabled="loading" />
            <el-button type="primary" v-if="can('blog:link:update')" link @click="edit(row)">编辑</el-button>
            <RowMoreActions :items="[
              {
                label: '详情',
                allowed: can('blog:link:query'),
                run: () => detailId = row.linkId,
                disabled: batch?.busy,
              },
              {
                label: '删除',
                allowed: can('blog:link:delete'),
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
      :path="`${linkApi.resource}/${detailId}`"
      title="友链详情"
      @close="detailId = ''"
    >
      <template #default="{ detail }">
        <el-descriptions-item label="友链 ID">{{ detail.linkId }}</el-descriptions-item>
        <el-descriptions-item label="站点名称">{{ detail.linkName }}</el-descriptions-item>
        <el-descriptions-item label="站点地址">{{ detail.url }}</el-descriptions-item>
        <el-descriptions-item label="头像">
          <ImagePreview v-if="detail.avatar" :src="detail.avatar" alt="友链头像" />
          <span v-else>未填写</span>
        </el-descriptions-item>
        <el-descriptions-item label="站点介绍">
          <p class="detail-text">{{ detail.description || '未填写' }}</p>
        </el-descriptions-item>
        <el-descriptions-item label="排序">{{ detail.sortOrder }}</el-descriptions-item>
        <el-descriptions-item label="审核状态"><StatusTag :value="detail.status" kind="link" /></el-descriptions-item>
        <el-descriptions-item label="友链来源">
          <AdminBadge :tone="sourceTones[detail.source]">
            {{ sourceLabel(detail.source) }}
          </AdminBadge>
        </el-descriptions-item>
        <el-descriptions-item label="申请人">
          <template v-if="detail.applicant">
            <span>{{ detail.applicant.nickname }}（ID：{{ detail.applicant.userId }}）</span>
            <el-button
              v-if="can('sys:user:query')"
              type="primary"
              link
              @click="detailUserId = detail.applicant.userId"
            >查看账号</el-button>
          </template>
          <span v-else>无</span>
        </el-descriptions-item>
        <el-descriptions-item label="创建时间">{{ formatTime(detail.createTime) }}</el-descriptions-item>
        <el-descriptions-item label="更新时间">{{ formatTime(detail.updateTime) }}</el-descriptions-item>
      </template>
    </ResourceDetail>
    <UserDetail
      v-if="detailUserId"
      :key="detailUserId"
      :user-id="detailUserId"
      @close="detailUserId = ''"
    />
    <el-dialog
      v-model="dialog"
      :title="id ? '编辑友链' : '新建友链'"
      width="620px"
      :close-on-click-modal="false"
      :show-close="!saving && !uploading"
      :close-on-press-escape="!saving && !uploading"
    >
      <form class="edit-form" @submit.prevent="save">
        <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
        <label>
          站点名称
          <el-input v-model="form.linkName" type="text" maxlength="100" required />
        </label>
        <label>
          站点地址
          <el-input v-model="form.url" type="url" maxlength="2048" required />
        </label>
        <label>
          绑定为本人申请（选填）
          <el-select
            v-if="can('sys:user:query') && (users || loadingUsers)"
            v-model="form.applicantId"
            :loading="loadingUsers"
            :disabled="saving"
            filterable
            clearable
            placeholder="请选择本站账号"
          >
            <el-option
              v-if="currentApplicant && !users?.some(user => user.userId === currentApplicant.userId)"
              :label="`${currentApplicant.nickname}（${currentApplicant.userId}）`"
              :value="currentApplicant.userId"
            />
            <el-option
              v-for="user in users"
              :key="user.userId"
              :label="`${user.nickname} · ${user.username}（${user.userId}）`"
              :value="user.userId"
            />
          </el-select>
          <el-input
            v-else
            v-model.trim="form.applicantId"
            :disabled="saving"
            pattern="[1-9][0-9]{0,18}"
            placeholder="填写用户 ID"
            clearable
          />
          <span v-if="usersError" role="alert">账号列表加载失败，可填写用户 ID。{{ usersError }}</span>
          <span class="muted-text">绑定后，该用户可在博客查看和撤回这条友链。</span>
        </label>
        <DisplayImageField
          usage="LINK_AVATAR"
          v-model="form.avatar"
          v-model:uploading="uploading"
          label="头像地址"
          :disabled="saving"
        />
        <label>
          站点介绍
          <el-input v-model="form.description" type="textarea" :rows="4" maxlength="255" />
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
          审核状态
          <el-radio-group v-model="form.status" :disabled="saving || (Boolean(id) && !can('blog:link:update'))">
            <el-radio :value="0">待审核</el-radio>
            <el-radio :value="1">展示中</el-radio>
            <el-radio :value="2">驳回 / 下架</el-radio>
          </el-radio-group>
        </label>
        <div class="dialog-actions">
          <el-button :disabled="saving || uploading" @click="dialog = false">取消</el-button>
          <el-button type="primary" native-type="submit" :loading="saving" :disabled="uploading">保存友链</el-button>
        </div>
      </form>
    </el-dialog>
  </section>
</template>
