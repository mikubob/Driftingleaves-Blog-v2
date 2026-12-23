<script setup>
/**
 * 评论管理页面 - 提供后台文章评论的筛选查询、审核流转与批量清理界面
 * 支持按审核状态分栏、文章 ID 与评论者 ID 筛选，支持评论详情查看、单条与批量通过/驳回及级联删除子回复。
 */
import { useDialogRequest, useList } from '@/composables/useList.js'
import * as commentApi from '@/api/comment.js'
import RowMoreActions from '@/components/table/RowMoreActions.vue'
import { onMounted, reactive, ref, computed, watch } from 'vue'
import { useRoute } from 'vue-router'
import { prepareBatch, batchReview } from '@/utils/batch.js'
import { can } from '@/stores/session.js'
import RequestError from '@/components/common/RequestError.vue'
import DiscussionTable from '@/components/table/DiscussionTable.vue'
import DiscussionDetail from '@/components/table/DiscussionDetail.vue'

// 路由信息、评论列表分页状态与本地筛选表单
const route = useRoute()
const listRoute = route.name
const initialFilters = { articleId: '', userId: '', status: '' }
const list = useList(commentApi.resource, initialFilters)
const { error, load } = list
const filters = reactive({ ...initialFilters })
const table = ref(null)

/**
 * 同步筛选表单条件并从第一页重新查询评论列表
 *
 * @returns {Promise<void>} 列表查询请求 Promise
 */
function search() {
  Object.assign(list.filters, filters)
  return load(true)
}

/**
 * 重置筛选表单与查询参数并重新加载默认列表
 *
 * @returns {Promise<void>} 列表重置查询请求 Promise
 */
function reset() {
  Object.assign(filters, initialFilters)
  return list.reset()
}

/**
 * 切换顶部审核状态分栏并同步筛选条件后查询第一页
 *
 * @param {number|''} status 审核状态值，空字符串表示全部评论
 * @returns {Promise<void>} 列表查询请求 Promise
 */
function switchStatus(status) {
  filters.status = status
  Object.assign(list.filters, filters)
  return load(true)
}

// 评论详情弹窗状态与行操作互斥锁
const detail = ref(null)
const detailVisible = ref(false)
const busy = ref(false)
const dialogRequest = useDialogRequest()

/**
 * 查询并打开单条评论的完整详情弹窗
 *
 * @param {Object} row 当前评论行记录
 * @returns {Promise<void>} 详情查询请求 Promise
 */
function view(row) {
  return dialogRequest.run(
    (signal) => commentApi.getDetail(row.commentId, signal),
    (result) => {
      detail.value = result.data
      detailVisible.value = true
    }
  )
}

/**
 * 提交单条评论的审核状态（通过或驳回）
 *
 * @param {Object} row 当前评论行记录
 * @param {1|2} status 目标审核状态，1 为通过，2 为驳回
 * @returns {Promise<void>} 审核提交完成后的 Promise
 */
async function review(row, status) {
  if (busy.value) {
    return
  }
  busy.value = true
  try {
    // 1. 构造单条批量负载提交审核结果
    const payload = prepareBatch('commentId', [row])
    await commentApi.review({ ...payload, status })
    // 2. 提示审核结果并刷新当前列表
    ElMessage.success(status === 1 ? '评论已通过' : '评论已驳回')
    await load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    busy.value = false
  }
}

/**
 * 二次确认后删除单条评论及其全部层级子回复
 *
 * @param {Object} row 当前评论行记录
 * @returns {Promise<void>} 删除完成后的 Promise
 */
async function remove(row) {
  if (busy.value) {
    return
  }
  busy.value = true
  try {
    // 1. 删除前明确告知会连带清理全部子回复并等待确认
    await ElMessageBox.confirm('删除这条评论及其全部子回复？删除后无法恢复。', '删除评论', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    busy.value = false
    return
  }
  try {
    // 2. 确认后调用批量删除接口清理记录并刷新列表
    await commentApi.deleteBatch({ ids: [row.commentId] })
    ElMessage.success('评论已删除')
    await load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    busy.value = false
  }
}

// 挂载时支持从仪表盘携带待审核查询参数直接定位分栏
onMounted(() => {
  if (route.query.status === '0') {
    switchStatus(0)
    return
  }
  load()
})

// 从仪表盘跳入已被 KeepAlive 缓存的评论页时，同样响应待审筛选参数
watch(() => [route.name, route.query.status], ([name, status]) => {
  if (name === listRoute && status === '0') {
    switchStatus(0)
  }
})

// 按评论审核与管理权限动态生成的批量操作配置
const batchActions = computed(() => {
  const actions = []
  if (can('blog:comment:review')) {
    actions.push({
      label: '批量通过',
      type: 'success',
      ...batchReview,
      body: { status: 1 },
    }, {
      label: '批量驳回',
      type: 'warning',
      ...batchReview,
      body: { status: 2 },
    })
  }
  if (can('blog:comment:moderate')) {
    actions.push({
      label: '批量删除',
      path: 'batch-delete',
      danger: true,
      warning: '所选评论及其全部层级回复都会删除，包括其他用户的回复，无法恢复。',
    })
  }
  return actions
})
</script>

<template>
  <section>
    <div class="page-header">
      <div>
        <h1>评论管理</h1>
      </div>
    </div>
    <div class="page-tabs">
      <button
        v-for="tab in [
          { value: '', label: '全部评论' },
          { value: 0, label: '待审核' },
          { value: 1, label: '已通过' },
          { value: 2, label: '已驳回' },
        ]"
        :key="String(tab.value)"
        :class="{ active: filters.status === tab.value }"
        :aria-pressed="filters.status === tab.value"
        @click="switchStatus(tab.value)"
      >
        {{ tab.label }}
      </button>
    </div>
    <el-card class="filter-card" shadow="never">
      <form class="filter-form" aria-label="筛选评论" @submit.prevent="search">
        <el-input
          v-model="filters.articleId"
          aria-label="文章 ID"
          placeholder="文章 ID"
          pattern="[1-9][0-9]{0,18}"
          clearable
        />
        <el-input
          v-model="filters.userId"
          aria-label="评论者 ID"
          placeholder="评论者 ID"
          pattern="[1-9][0-9]{0,18}"
          clearable
        />
        <el-button native-type="submit" type="primary" :disabled="table?.disabled">查询</el-button>
        <el-button :disabled="table?.disabled" @click="reset">重置</el-button>
      </form>
    </el-card>
    <RequestError :message="error" @retry="load()" />
    <DiscussionTable ref="table" kind="comment" :list="list" :actions="batchActions" :busy="busy">
      <template #actions="{ row, disabled }">
        <el-button link :disabled="disabled" @click="view(row)">查看</el-button>
        <el-button
          v-if="can('blog:comment:review') && row.status !== 1"
          link type="success" :disabled="disabled" @click="review(row, 1)"
        >通过</el-button>
        <RowMoreActions :disabled="disabled" :items="[
          {
            label: '驳回',
            allowed: can('blog:comment:review') && row.status !== 2,
            run: () => review(row, 2),
          },
          {
            label: '删除',
            allowed: can('blog:comment:moderate'),
            run: () => remove(row),
            danger: true,
          },
        ]" />
      </template>
    </DiscussionTable>
    <el-dialog v-model="detailVisible" title="评论详情" width="580px" destroy-on-close :close-on-click-modal="false">
      <DiscussionDetail v-if="detail" kind="comment" :detail="detail" />
      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </section>
</template>
