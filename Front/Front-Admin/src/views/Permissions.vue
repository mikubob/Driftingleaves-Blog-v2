<script setup>
/**
 * 权限管理页面 - 提供后台系统权限码的展示与维护界面
 * 支持按启用状态分栏、关键词与模块标识筛选，提供新建/编辑权限弹窗、单条删除以及批量启用/禁用/删除（受菜单引用或后端固定权限保护）。
 */
import { useFormError, nullable } from '@/utils/form.js'
import { useDialogRequest, useList } from '@/composables/useList.js'
import * as permissionApi from '@/api/permission.js'
import { onMounted, reactive, ref, computed } from 'vue'
import { prepareBatch, syncRowStatus, batchStatus } from '@/utils/batch.js'
import { can } from '@/stores/session.js'
import { formatTime } from '@/utils/format.js'
import ListPager from '@/components/common/ListPager.vue'
import RequestError from '@/components/common/RequestError.vue'
import BatchActions from '@/components/table/BatchActions.vue'
import RowStatusActions from '@/components/table/RowStatusActions.vue'
import StatusTag from '@/components/common/StatusTag.vue'
import AdminIcon from '@/components/common/AdminIcon.vue'

// 表单错误提示与权限分页列表状态
const { formError, reportFormError } = useFormError()
const {
  filters, rows, page, pageSize, total, totalPages, loading, error, load, reset, changePage, changePageSize,
} = useList(
  permissionApi.resource,
  { keyword: '', status: '', module: '' },
)

// 编辑弹窗状态、提交/删除锁及权限表单数据
const dialog = ref(false)
const saving = ref(false)
const deleting = ref(false)
const id = ref('')
const initialStatus = ref(1)
const form = reactive({
  permissionCode: '',
  permissionName: '',
  module: '',
  description: '',
  status: 1,
})
const dialogRequest = useDialogRequest()

/**
 * 打开新建或编辑权限弹窗
 * 新增时初始化空白表单；编辑时按 ID 拉取最新权限详情并回填表单与原始状态。
 *
 * @param {Object} [row] 待编辑的权限行记录，新建时不传
 * @returns {Promise<void>|undefined} 编辑模式返回详情加载 Promise，新建模式无返回值
 */
function edit(row) {
  formError.value = ''
  if (saving.value) {
    return
  }
  // 1. 新建权限：取消未完成详情请求并重置默认字段
  if (!row) {
    dialogRequest.cancel()
    id.value = ''
    initialStatus.value = 1
    Object.assign(form, {
      permissionCode: '',
      permissionName: '',
      module: '',
      description: '',
      status: 1,
    })
    dialog.value = true
    return
  }
  // 2. 编辑权限：查询最新详情后回填表单与初始启用状态
  return dialogRequest.run(
    (signal) => permissionApi.getDetail(row.permissionId, signal),
    (result) => {
      id.value = row.permissionId
      const data = result.data
      initialStatus.value = data.status
      Object.assign(form, {
        permissionCode: data.permissionCode,
        permissionName: data.permissionName,
        module: data.module,
        description: data.description || '',
        status: data.status,
      })
      dialog.value = true
    }
  )
}

/**
 * 提交保存权限配置
 * 新建时随基础资料提交权限码和初始状态；编辑时仅在启用状态变更后单独调用状态更新接口。
 *
 * @returns {Promise<void>} 保存完成后的 Promise
 */
async function save() {
  if (saving.value) {
    return
  }
  formError.value = ''
  saving.value = true
  try {
    // 1. 组装基础字段并提交保存（新建时携带权限码和启用状态）
    const body = {
      permissionName: form.permissionName,
      module: form.module,
      description: nullable(form.description),
    }
    if (!id.value) {
      body.status = form.status
      body.permissionCode = form.permissionCode
    }
    await permissionApi.save(id.value, body)
    // 2. 编辑模式下如启用状态变更则单独同步状态
    if (id.value && form.status !== initialStatus.value) {
      await syncRowStatus(permissionApi.resource, id.value, 'batch-status', {
        status: form.status,
      })
      initialStatus.value = form.status
    }
    dialog.value = false
    ElMessage.success('权限已保存')
    load()
  } catch (failure) {
    reportFormError(failure)
  } finally {
    saving.value = false
  }
}

/**
 * 二次确认后删除单条权限记录
 *
 * @param {Object} row 当前权限行记录
 * @returns {Promise<void>} 删除完成后的 Promise
 */
async function remove(row) {
  if (deleting.value || batch.value?.busy) {
    return
  }
  deleting.value = true
  try {
    // 1. 删除前弹窗确认权限名称
    await ElMessageBox.confirm(`确认删除「${row.permissionName}」？`, '删除权限', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    deleting.value = false
    return
  }
  try {
    // 2. 确认后调用批量删除接口移除记录并刷新列表
    const payload = prepareBatch('permissionId', [row])
    await permissionApi.deleteBatch(payload)
    ElMessage.success('权限已删除')
    load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    deleting.value = false
  }
}

onMounted(load)

/**
 * 切换顶部启用状态分栏并重置到第一页重新查询
 *
 * @param {number|''} status 启用状态筛选值，空字符串表示全部权限
 * @returns {void}
 */
function switchStatus(status) {
  filters.status = status
  load(true)
}

// 批量操作组件、表格引用及按权限生成的批量启停与删除配置
const batch = ref(null)
const batchTable = ref(null)
const batchActions = computed(() => {
  const actions = []
  if (can('sys:permission:update')) {
    actions.push(
      { label: '批量启用', type: 'success', ...batchStatus, body: { status: 1 } },
      { label: '批量禁用', type: 'warning', ...batchStatus, body: { status: 0 }, warning: '状态变化，相关用户的会话将被撤销，必须保留至少一个有效管理员。' },
    )
  }
  if (can('sys:permission:delete')) {
    actions.push({
      label: '批量删除',
      path: 'batch-delete',
      danger: true,
      warning: '固定后端权限和被菜单引用的权限不可删除，受影响会话将退出登录。',
    })
  }
  return actions
})
</script>

<template>
  <section>
    <div class="page-header">
      <div>
        <h1>权限管理</h1>
      </div>
      <el-button v-if="can('sys:permission:create')" type="primary" @click="edit()">
        <AdminIcon name="plus" />
        新建权限
      </el-button>
    </div>
    <div class="page-tabs">
      <button
        v-for="tab in [
          { value: '', label: '全部权限' },
          { value: 1, label: '已启用' },
          { value: 0, label: '已禁用' },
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
          placeholder="搜索权限名称或权限码"
          maxlength="100"
          clearable
        />
        <el-input
          v-model="filters.module"
          aria-label="权限模块"
          placeholder="权限模块，例如 sys"
          pattern="[a-z][a-z0-9_]{0,31}"
          maxlength="32"
          clearable
        />
        <el-button type="primary" native-type="submit">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </form>
    </el-card>
    <RequestError :message="error" @retry="load()" />
    <el-card shadow="never">
      <div class="card-heading">
        <h2>权限列表</h2>
        <el-button class="action-icon-button" aria-label="刷新列表" @click="load()">
          <AdminIcon name="refresh" />
        </el-button>
      </div>
            <BatchActions
        ref="batch" :resource="permissionApi.resource" id-key="permissionId"
        :rows="rows" :table="batchTable" :actions="batchActions"
        :disabled="loading || !!error || deleting" @completed="load()"
      />
      <el-table
        ref="batchTable"
        @selection-change="batch?.select"
        v-if="!error"
        v-loading="loading || deleting || batch?.busy"
        :data="rows"
        row-key="permissionId"
        border
        stripe
        empty-text="暂无权限"
      >
        <el-table-column v-if="batchActions.length" type="selection" width="48" fixed="left" :selectable="batch?.selectable" />
        <el-table-column
          prop="permissionName"
          label="权限名称"
          min-width="160"
          show-overflow-tooltip
        />
        <el-table-column
          prop="permissionCode"
          label="权限码"
          min-width="240"
          show-overflow-tooltip
        />
        <el-table-column prop="module" label="模块" min-width="100" show-overflow-tooltip />
        <el-table-column label="说明" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">{{ row.description || '—' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }"><StatusTag :value="row.status" kind="enabled" /></template>
        </el-table-column>
        <el-table-column label="更新时间" width="180" align="right">
          <template #default="{ row }">{{ formatTime(row.updateTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" align="right" width="240" fixed="right">
          <template #default="{ row }">
            <RowStatusActions :row="row" :actions="batchActions" :batch="batch" :disabled="loading" />
            <el-button type="primary" v-if="can('sys:permission:update')" link @click="edit(row)">编辑</el-button>
            <el-button type="danger" v-if="can('sys:permission:delete')" link @click="remove(row)">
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
      :title="id ? '编辑权限' : '新建权限'"
      width="620px"
      :close-on-click-modal="false"
      :show-close="!saving"
      :close-on-press-escape="!saving"
    >
      <form class="edit-form" @submit.prevent="save">
        <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
        <label>
          权限码
          <el-input
            v-model="form.permissionCode"
            required
            maxlength="100"
            :disabled="Boolean(id)"
            placeholder="模块:资源:动作"
          />
        </label>
        <label>
          权限名称
          <el-input v-model="form.permissionName" type="text" maxlength="64" required />
        </label>
        <label>
          模块标识
          <el-input v-model="form.module" type="text" maxlength="32" required />
        </label>
        <label>
          说明
          <el-input v-model="form.description" type="textarea" :rows="4" maxlength="255" />
        </label>
        <label>
          启用权限
          <el-switch
            v-model="form.status"
            :active-value="1"
            :inactive-value="0"
            :disabled="saving || (Boolean(id) && !can('sys:permission:update'))"
          />
        </label>
        <div class="dialog-actions">
          <el-button :disabled="saving" @click="dialog = false">取消</el-button>
          <el-button type="primary" native-type="submit" :loading="saving">保存权限</el-button>
        </div>
      </form>
    </el-dialog>
  </section>
</template>
