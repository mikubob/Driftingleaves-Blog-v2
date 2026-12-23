<script setup>
/**
 * 分类管理页面 - 提供后台文章分类的展示与维护界面
 * 支持按展示状态分栏和关键词筛选，提供分类详情查看、新建/编辑弹窗、手动拖拽排序以及单条与批量展示/隐藏/删除功能。
 */
import { useFormError, nullable } from '@/utils/form.js'
import { useDialogRequest, useList } from '@/composables/useList.js'
import * as categoryApi from '@/api/category.js'
import RowMoreActions from '@/components/table/RowMoreActions.vue'
import ResourceDetail from '@/components/common/ResourceDetail.vue'
import { onMounted, reactive, ref, computed } from 'vue'
import { prepareBatch, syncRowStatus, batchStatus } from '@/utils/batch.js'
import { can } from '@/stores/session.js'
import { formatTime } from '@/utils/format.js'
import ListPager from '@/components/common/ListPager.vue'
import RequestError from '@/components/common/RequestError.vue'
import BatchActions from '@/components/table/BatchActions.vue'
import ManualOrder from '@/components/table/ManualOrder.vue'
import StatusTag from '@/components/common/StatusTag.vue'
import AdminIcon from '@/components/common/AdminIcon.vue'

// 表单错误提示与分类分页列表状态
const { formError, reportFormError } = useFormError()
const {
  filters, rows, page, pageSize, total, totalPages, loading, error, load, reset, changePage, changePageSize,
} = useList(
  categoryApi.resource,
  { keyword: '', status: '' },
)

// 详情弹窗、新建/编辑弹窗、并发互斥锁及表单数据
const detailId = ref('')
const dialog = ref(false)
const saving = ref(false)
const deleting = ref(false)
const changingStatus = ref(false)
const id = ref('')
const initialStatus = ref(1)
const form = reactive({ categoryName: '', slug: '', description: '', sortOrder: 0, status: 1 })
const dialogRequest = useDialogRequest()

/**
 * 打开新建或编辑分类弹窗
 * 新增时直接重置表单；编辑时先拉取最新分类详情再回填表单并展示弹窗。
 *
 * @param {Object} [row] 待编辑的分类行记录，新建时不传
 * @returns {Promise<void>|undefined} 编辑模式返回详情加载 Promise，新建模式无返回值
 */
function edit(row) {
  formError.value = ''
  if (saving.value) {
    return
  }
  // 1. 新建分类：取消残留的详情请求并重置表单默认值
  if (!row) {
    dialogRequest.cancel()
    id.value = ''
    initialStatus.value = 1
    Object.assign(form, { categoryName: '', slug: '', description: '', sortOrder: 0, status: 1 })
    dialog.value = true
    return
  }
  // 2. 编辑分类：查询最新详情后回填表单和原始状态
  return dialogRequest.run(
    (signal) => categoryApi.getDetail(row.categoryId, signal),
    (result) => {
      id.value = row.categoryId
      initialStatus.value = result.data.status
      Object.assign(form, {
        categoryName: result.data.categoryName,
        slug: result.data.slug,
        description: result.data.description || '',
        sortOrder: result.data.sortOrder,
        status: result.data.status,
      })
      dialog.value = true
    }
  )
}

/**
 * 提交保存分类资料
 * 新建时随资料一起提交展示状态；编辑时仅在状态发生变化后额外调用状态同步接口。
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
    // 1. 组装分类基础资料，新建时附带初始状态并保存
    const body = {
      categoryName: form.categoryName,
      slug: form.slug,
      description: nullable(form.description),
      sortOrder: form.sortOrder,
    }
    if (!id.value) {
      body.status = form.status
    }
    await categoryApi.save(id.value, body)
    // 2. 编辑模式下如展示状态变更则单独调用状态更新接口
    if (id.value && form.status !== initialStatus.value) {
      await syncRowStatus(categoryApi.resource, id.value, 'batch-status', {
        status: form.status,
      })
      initialStatus.value = form.status
    }
    // 3. 关闭弹窗、提示成功并刷新列表
    dialog.value = false
    ElMessage.success('分类已保存')
    load()
  } catch (failure) {
    reportFormError(failure)
  } finally {
    saving.value = false
  }
}

/**
 * 切换单条分类的展示或隐藏状态
 * 复用批量状态更新接口，不随资料编辑接口一并提交。
 *
 * @param {Object} row 当前分类行记录
 * @returns {Promise<void>} 状态切换完成后的 Promise
 */
async function changeStatus(row) {
  const status = row.status === 1 ? 0 : 1
  const title = status === 1 ? '展示分类' : '隐藏分类'
  if (changingStatus.value) {
    return
  }
  changingStatus.value = true
  try {
    // 1. 弹窗确认将要切换的目标状态
    await ElMessageBox.confirm(`确认${title}「${row.categoryName}」？`, title, {
      confirmButtonText: '确认', cancelButtonText: '取消', type: 'warning',
    })
  } catch {
    changingStatus.value = false
    return
  }
  try {
    // 2. 构造单条批量负载提交状态变更并刷新列表
    const payload = prepareBatch('categoryId', [row])
    await categoryApi.updateStatus({ ...payload, status })
    ElMessage.success(`${title}成功`)
    load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    changingStatus.value = false
  }
}

/**
 * 二次确认后删除指定分类
 * 删除后关联文章会被保留，仅解除其所属分类关系。
 *
 * @param {Object} row 当前分类行记录
 * @returns {Promise<void>} 删除完成后的 Promise
 */
async function remove(row) {
  if (deleting.value || batch.value?.busy) {
    return
  }
  deleting.value = true
  try {
    // 1. 删除前提示关联文章的处理方式并等待确认
    await ElMessageBox.confirm(
      `删除分类「${row.categoryName}」？已有文章会保留并移除分类关联。`,
      '删除分类',
      { confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    deleting.value = false
    return
  }
  try {
    // 2. 确认后通过批量删除接口提交单条记录并刷新列表
    const payload = prepareBatch('categoryId', [row])
    await categoryApi.deleteBatch(payload)
    ElMessage.success('分类已删除')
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
 * @param {number|''} status 状态筛选值，空字符串表示全部
 * @returns {void}
 */
function switchStatus(status) {
  filters.status = status
  load(true)
}

// 批量操作组件、表格引用及按权限生成的批量动作配置
const batch = ref(null)
const batchTable = ref(null)
const batchActions = computed(() => {
  const actions = []
  if (can('blog:category:update')) {
    actions.push(
      {
        label: '批量展示', type: 'success', ...batchStatus, body: { status: 1 },
      },
      {
        label: '批量隐藏', type: 'warning', ...batchStatus, body: { status: 0 },
      },
    )
  }
  if (can('blog:category:delete')) {
    actions.push({
      label: '批量删除',
      path: 'batch-delete',
      danger: true,
      warning: '文章保留，所属分类将置空。',
    })
  }
  return actions
})
</script>

<template>
  <section>
    <div class="page-header">
      <div>
        <h1>分类管理</h1>
      </div>
      <el-button v-if="can('blog:category:create')" type="primary" @click="edit()">
        <AdminIcon name="plus" />
        新建分类
      </el-button>
    </div>
    <div class="page-tabs">
      <button
        v-for="tab in [
          { value: '', label: '全部分类' },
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
          aria-label="分类关键词"
          placeholder="搜索分类名称"
          clearable
          maxlength="100"
        />
        <el-button type="primary" native-type="submit">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </form>
    </el-card>
    <RequestError :message="error" @retry="load()" />
    <el-card shadow="never">
      <div class="card-heading">
        <h2>分类列表</h2>
        <div class="heading-actions">
          <ManualOrder
            v-if="can('blog:category:update')"
            :resource="categoryApi.resource"
            :disabled="loading || !!error || batch?.busy"
            @saved="load()"
          />
          <el-button class="action-icon-button" aria-label="刷新分类" @click="load()">
            <AdminIcon name="refresh" />
          </el-button>
        </div>
      </div>
            <BatchActions
        ref="batch" :resource="categoryApi.resource" id-key="categoryId"
        :rows="rows" :table="batchTable" :actions="batchActions"
        :disabled="loading || changingStatus || !!error" @completed="load()"
      />
      <el-table
        ref="batchTable"
        @selection-change="batch?.select"
        v-if="!error"
        v-loading="loading || changingStatus || deleting || batch?.busy"
        :data="rows"
        row-key="categoryId"
        border
        stripe
        empty-text="暂无分类"
      >
        <el-table-column v-if="batchActions.length" type="selection" width="48" fixed="left" :selectable="batch?.selectable" />
        <el-table-column prop="categoryName" label="分类名称" min-width="160" />
        <el-table-column prop="slug" label="URL 标识" min-width="160" />
        <el-table-column prop="description" label="描述" min-width="200" show-overflow-tooltip />
        <el-table-column prop="sortOrder" label="排序" width="80" align="right" />
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }"><StatusTag :value="row.status" /></template>
        </el-table-column>
        <el-table-column label="更新时间" width="180" align="right">
          <template #default="{ row }">{{ formatTime(row.updateTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" align="right" width="260" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="can('blog:category:query')"
              type="primary"
              link
              :disabled="changingStatus || batch?.busy"
              @click="detailId = row.categoryId"
            >详情</el-button>
            <el-button type="primary" v-if="can('blog:category:update')" link @click="edit(row)">编辑</el-button>
            <RowMoreActions :items="[
              {
                label: row.status === 1 ? '隐藏' : '展示',
                allowed: can('blog:category:update'),
                run: () => changeStatus(row),
                disabled: changingStatus || batch?.busy,
              },
              {
                label: '删除',
                allowed: can('blog:category:delete'),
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
      :path="`${categoryApi.resource}/${detailId}`"
      title="分类详情"
      @close="detailId = ''"
    >
      <template #default="{ detail }">
        <el-descriptions-item label="分类 ID">{{ detail.categoryId }}</el-descriptions-item>
        <el-descriptions-item label="分类名称">{{ detail.categoryName }}</el-descriptions-item>
        <el-descriptions-item label="URL 标识">{{ detail.slug }}</el-descriptions-item>
        <el-descriptions-item label="描述">
          <p class="detail-text">{{ detail.description || '未填写' }}</p>
        </el-descriptions-item>
        <el-descriptions-item label="排序">{{ detail.sortOrder }}</el-descriptions-item>
        <el-descriptions-item label="展示状态"><StatusTag :value="detail.status" /></el-descriptions-item>
        <el-descriptions-item label="创建时间">{{ formatTime(detail.createTime) }}</el-descriptions-item>
        <el-descriptions-item label="更新时间">{{ formatTime(detail.updateTime) }}</el-descriptions-item>
      </template>
    </ResourceDetail>
    <el-dialog
      v-model="dialog"
      :title="id ? '编辑分类' : '新建分类'"
      width="560px"
      :close-on-click-modal="false"
      :show-close="!saving"
      :close-on-press-escape="!saving"
    >
      <form class="edit-form" @submit.prevent="save">
        <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
        <label>
          分类名称
          <el-input v-model="form.categoryName" required maxlength="64" />
        </label>
        <label>
          URL 标识
          <el-input
            v-model="form.slug"
            required
            maxlength="100"
            pattern="[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*"
            placeholder="例如 technology"
          />
        </label>
        <label>
          描述
          <el-input v-model="form.description" type="textarea" :rows="3" maxlength="255" />
        </label>
        <div class="form-row">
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
            展示分类
            <el-switch
              v-model="form.status"
              :active-value="1"
              :inactive-value="0"
              :disabled="saving || (Boolean(id) && !can('blog:category:update'))"
            />
          </label>
        </div>
        <div class="dialog-actions">
          <el-button :disabled="saving" @click="dialog = false">取消</el-button>
          <el-button type="primary" native-type="submit" :loading="saving">保存分类</el-button>
        </div>
      </form>
    </el-dialog>
  </section>
</template>
