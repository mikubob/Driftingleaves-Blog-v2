<script setup>
/**
 * 留言管理页面 - 提供后台访客留言的筛选查询、审核流转、官方回复与清理界面
 * 支持按审核状态分栏、作者 ID、公开/悄悄话属性及时间范围筛选，提供留言详情弹窗、带格式和邮件通知开关的回复弹窗以及批量审核与级联删除。
 */
import { useFormError } from '@/utils/form.js'
import { useDialogRequest, useList } from '@/composables/useList.js'
import * as messageApi from '@/api/message.js'
import RowMoreActions from '@/components/table/RowMoreActions.vue'
import { onMounted, reactive, ref, computed, watch } from 'vue'
import { useRoute } from 'vue-router'
import { prepareBatch, batchReview } from '@/utils/batch.js'
import { can } from '@/stores/session.js'
import RequestError from '@/components/common/RequestError.vue'
import DiscussionTable from '@/components/table/DiscussionTable.vue'
import DiscussionDetail from '@/components/table/DiscussionDetail.vue'

// 表单错误提示、路由信息、留言分页列表与本地筛选条件
const { formError, reportFormError } = useFormError()
const route = useRoute()
const listRoute = route.name
const initialFilters = { status: '', userId: '', isSecret: '', begin: '', end: '' }
const list = useList(messageApi.resource, initialFilters)
const { error, load } = list
const filters = reactive({ ...initialFilters })
const table = ref(null)

/**
 * 同步筛选条件并从第一页查询留言列表
 *
 * @returns {Promise<void>} 列表查询请求 Promise
 */
function search() {
  Object.assign(list.filters, filters)
  return load(true)
}

/**
 * 重置筛选表单与查询条件并重新加载默认列表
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
 * @param {number|''} status 审核状态值，空字符串表示全部留言
 * @returns {Promise<void>} 列表查询请求 Promise
 */
function switchStatus(status) {
  filters.status = status
  Object.assign(list.filters, filters)
  return load(true)
}

// 详情弹窗、回复弹窗、行操作锁与回复表单数据
const detail = ref(null)
const detailVisible = ref(false)
const replyVisible = ref(false)
const busy = ref(false)
const reply = reactive({ content: '', contentFormat: 0, notifyReply: 0 })
const dialogRequest = useDialogRequest()

/**
 * 查询留言完整详情并打开详情或回复弹窗
 *
 * @param {Object} row 当前留言行记录
 * @param {boolean} [replying=false] 为 true 时打开回复弹窗，否则打开只读详情弹窗
 * @returns {Promise<void>} 详情查询请求 Promise
 */
function view(row, replying = false) {
  formError.value = ''
  return dialogRequest.run(
    (signal) => messageApi.getDetail(row.messageId, signal),
    (result) => {
      detail.value = result.data
      if (replying) {
        Object.assign(reply, { content: '', contentFormat: 0, notifyReply: 0 })
        replyVisible.value = true
      } else {
        detailVisible.value = true
      }
    }
  )
}

/**
 * 提交单条留言的审核状态（通过或驳回）
 *
 * @param {Object} row 当前留言行记录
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
    const payload = prepareBatch('messageId', [row])
    await messageApi.review({ ...payload, status })
    // 2. 提示成功并刷新列表
    ElMessage.success('审核状态已更新')
    await load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    busy.value = false
  }
}

/**
 * 提交对当前留言的后台官方回复
 * 支持纯文本或 Markdown 格式，并可选择是否触发邮件通知。
 *
 * @returns {Promise<void>} 回复提交完成后的 Promise
 */
async function sendReply() {
  if (busy.value) {
    return
  }
  formError.value = ''
  busy.value = true
  try {
    // 1. 提交回复正文、内容格式与邮件通知开关
    await messageApi.reply(detail.value.messageId, {
      content: reply.content,
      contentFormat: reply.contentFormat,
      notifyReply: reply.notifyReply,
    })
    // 2. 关闭回复弹窗、提示成功并刷新留言列表
    replyVisible.value = false
    ElMessage.success('回复已提交')
    await load()
  } catch (failure) {
    reportFormError(failure)
  } finally {
    busy.value = false
  }
}

/**
 * 二次确认后删除单条留言及其全部层级子回复
 *
 * @param {Object} row 当前留言行记录
 * @returns {Promise<void>} 删除完成后的 Promise
 */
async function remove(row) {
  if (busy.value) {
    return
  }
  busy.value = true
  try {
    // 1. 删除前提示将连带删除所有子回复并等待确认
    await ElMessageBox.confirm('删除这条留言及其全部子回复？删除后无法恢复。', '删除留言', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    busy.value = false
    return
  }
  try {
    // 2. 确认后通过批量删除接口清理记录并刷新列表
    await messageApi.deleteBatch({ ids: [row.messageId] })
    ElMessage.success('留言已删除')
    await load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    busy.value = false
  }
}

// 挂载时支持从仪表盘待审链接自动切到“待审核”分栏
onMounted(() => {
  if (route.query.status === '0') {
    switchStatus(0)
    return
  }
  load()
})

// 从仪表盘跳入已缓存页面时，同样响应待审核筛选参数
watch(() => [route.name, route.query.status], ([name, status]) => {
  if (name === listRoute && status === '0') {
    switchStatus(0)
  }
})

// 按留言审核与管理权限动态生成的批量操作配置
const batchActions = computed(() => {
  const actions = []
  if (can('blog:message:review', true)) {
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
  if (can('blog:message:moderate', true)) {
    actions.push({
      label: '批量删除',
      path: 'batch-delete',
      danger: true,
      warning: '所选留言及其全部层级回复（包括悄悄话）都会删除，无法恢复。',
    })
  }
  return actions
})
</script>

<template>
  <section>
    <div class="page-header">
      <div>
        <h1>留言管理</h1>
      </div>
    </div>
    <div class="page-tabs">
      <button
        v-for="tab in [
          { value: '', label: '全部留言' },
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
      <form class="filter-form" aria-label="筛选留言" @submit.prevent="search">
        <el-input
          v-model="filters.userId"
          aria-label="作者 ID"
          placeholder="作者 ID"
          pattern="[1-9][0-9]{0,18}"
          clearable
        />
        <el-select
          v-model="filters.isSecret"
          aria-label="私密状态"
          placeholder="全部可见性"
          clearable
        >
          <el-option label="公开留言" :value="0" />
          <el-option label="悄悄话" :value="1" />
        </el-select>
        <el-date-picker
          v-model="filters.begin"
          type="datetime"
          placeholder="开始时间（含）"
          aria-label="开始时间"
          value-format="YYYY-MM-DDTHH:mm:ss.SSSZ"
        />
        <el-date-picker
          v-model="filters.end"
          type="datetime"
          placeholder="结束时间（不含）"
          aria-label="结束时间"
          value-format="YYYY-MM-DDTHH:mm:ss.SSSZ"
        />
        <el-button native-type="submit" type="primary" :disabled="table?.disabled">查询</el-button>
        <el-button :disabled="table?.disabled" @click="reset">重置</el-button>
      </form>
    </el-card>
    <RequestError :message="error" @retry="load()" />
    <DiscussionTable ref="table" kind="message" :list="list" :actions="batchActions" :busy="busy">
      <template #actions="{ row, disabled }">
        <el-button link :disabled="disabled" @click="view(row)">查看</el-button>
        <el-button
          v-if="can('blog:message:review', true) && row.status !== 1"
          link type="success" :disabled="disabled" @click="review(row, 1)"
        >通过</el-button>
        <RowMoreActions :disabled="disabled" :items="[
          {
            label: '驳回',
            allowed: can('blog:message:review', true) && row.status !== 2,
            run: () => review(row, 2),
          },
          {
            label: '回复',
            allowed: can('blog:message:review', true),
            run: () => view(row, true),
          },
          {
            label: '删除',
            allowed: can('blog:message:moderate', true),
            run: () => remove(row),
            danger: true,
          },
        ]" />
      </template>
    </DiscussionTable>
    <el-dialog v-model="detailVisible" title="留言详情" width="580px" destroy-on-close :close-on-click-modal="false">
      <DiscussionDetail v-if="detail" kind="message" :detail="detail" />
      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
      </template>
    </el-dialog>
    <el-dialog
      v-model="replyVisible"
      title="回复留言"
      width="620px"
      :close-on-click-modal="false"
      :show-close="!busy"
      :close-on-press-escape="!busy"
    >
      <template v-if="detail">
        <blockquote class="reply-target">{{ detail.content }}</blockquote>
        <form class="edit-form" @submit.prevent="sendReply">
          <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
          <label>
            回复内容
            <el-input v-model="reply.content" type="textarea" :rows="6" required maxlength="2000" />
          </label>
          <label>
            内容格式
            <el-radio-group v-model="reply.contentFormat">
              <el-radio :value="0">纯文本</el-radio>
              <el-radio :value="1">Markdown</el-radio>
            </el-radio-group>
          </label>
          <label>
            邮件通知
            <el-switch v-model="reply.notifyReply" :active-value="1" :inactive-value="0" />
          </label>
          <div class="dialog-actions">
            <el-button :disabled="busy" @click="replyVisible = false">取消</el-button>
            <el-button type="primary" native-type="submit" :loading="busy">发送回复</el-button>
          </div>
        </form>
      </template>
    </el-dialog>
  </section>
</template>
