<script setup>
/**
 * 友链管理页面 - 提供后台友情链接的审核、展示与维护界面
 * 支持按审核状态分栏、关键词、友链来源和申请人 ID 筛选，提供友链详情与申请人账号查看、新建/编辑弹窗、手动排序及批量审核/下架/删除操作。
 */
import { nullable, useFormError } from '@/utils/form.js'
import { useDialogRequest, useLatestRequest, useList } from '@/composables/useList.js'
import { linkApi } from '@/api/resource.js'
import * as userApi from '@/api/user.js'
import RowMoreActions from '@/components/table/RowMoreActions.vue'
import ResourceDetail from '@/components/common/ResourceDetail.vue'
import UserDetail from '@/components/table/UserDetail.vue'
import ImagePreview from '@/components/media/ImagePreview.vue'
import DisplayImageField from '@/components/form/DisplayImageField.vue'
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
import AdminBadge from '@/components/common/AdminBadge.vue'
import AdminIcon from '@/components/common/AdminIcon.vue'

// 表单错误提示与友链分页列表状态
const { formError, reportFormError } = useFormError()
const {
  filters, rows, page, pageSize, total, totalPages, loading, error, load, reset, changePage, changePageSize,
} = useList(
  linkApi.resource,
  { keyword: '', status: '', source: '', applicantId: '' },
)

// 友链详情/申请人详情、编辑弹窗状态、申请人下拉选项与表单数据
const detailId = ref('')
const detailUserId = ref('')
const dialog = ref(false)
const saving = ref(false)
const deleting = ref(false)
const uploading = ref(false)
const id = ref('')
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
 * 加载用于绑定申请人的本站用户下拉选项
 * 仅在当前账号具备用户查询权限时发起请求；加载失败时表单降级为手动输入用户 ID。
 *
 * @returns {Promise<void>|undefined} 有权限时返回查询请求 Promise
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

// 编辑详情请求控制器，避免快速切换编辑行时旧响应覆盖表单
const dialogRequest = useDialogRequest()

/**
 * 打开新建或编辑友链弹窗
 * 新增时重置默认表单并拉取用户列表；编辑时查询友链最新详情回填表单及申请人信息。
 *
 * @param {Object} [row] 待编辑的友链行记录，新建时不传
 * @returns {Promise<void>|undefined} 编辑模式返回详情加载 Promise，新建模式无返回值
 */
function edit(row) {
  formError.value = ''
  if (saving.value) {
    return
  }
  // 1. 新建友链：取消残留详情请求、重置表单并异步加载可选申请人
  if (!row) {
    dialogRequest.cancel()
    id.value = ''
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
  // 2. 编辑友链：拉取最新详情后回填表单、申请人摘要与原始状态
  return dialogRequest.run(
    (signal) => linkApi.getDetail(row.linkId, signal),
    (result) => {
      id.value = row.linkId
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
    },
  )
}

/**
 * 保存友链资料及审核状态
 * 新建时随资料提交初始状态；编辑时仅在状态发生变化后额外调用状态更新接口。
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
    // 1. 组装友链基础资料并提交保存（新建时携带初始审核状态）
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
    await linkApi.save(id.value, body)
    // 2. 编辑模式下如审核状态发生变动，单独同步状态字段
    if (id.value && form.status !== initialStatus.value) {
      await syncRowStatus(linkApi.resource, id.value, 'batch-status', {
        status: form.status,
      })
      initialStatus.value = form.status
    }
    // 3. 关闭弹窗、提示成功并刷新友链列表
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
 * 二次确认后删除单条友链记录
 *
 * @param {Object} row 当前友链行记录
 * @returns {Promise<void>} 删除完成后的 Promise
 */
async function remove(row) {
  if (deleting.value || batch.value?.busy) {
    return
  }
  deleting.value = true
  try {
    // 1. 删除前弹出确认框核对站点名称
    await ElMessageBox.confirm(`确认删除「${row.linkName}」？`, '删除友链', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    deleting.value = false
    return
  }
  try {
    // 2. 确认后调用批量删除接口清理单条记录并刷新列表
    const payload = prepareBatch('linkId', [row])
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
 * 切换顶部审核状态分栏并从第一页重新查询
 *
 * @param {number|''} status 审核状态筛选值，空字符串表示全部友链
 * @returns {void}
 */
function switchStatus(status) {
  filters.status = status
  load(true)
}

// 友链来源中文名称与徽标色调映射
const sourceLabels = {
  APPLICATION: '博客申请',
  ADMIN: '后台创建',
}

const sourceTones = {
  APPLICATION: 'blue',
  ADMIN: 'teal',
}

/**
 * 格式化友链来源的中文展示名称
 *
 * @param {string} source 友链来源枚举值
 * @returns {string} 来源中文名称
 */
function sourceLabel(source) {
  return sourceLabels[source] || '未知来源'
}

// 批量操作组件、表格引用及按权限生成的批量操作配置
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
