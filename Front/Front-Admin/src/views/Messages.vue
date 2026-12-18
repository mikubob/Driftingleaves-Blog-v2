<script setup>
import { useFormError } from '@/composables/useFormError.js'
import { useDialogRequest } from '@/composables/useLatestRequest.js'
import * as messageApi from '@/api/message.js'
import RowMoreActions from '@/components/table/RowMoreActions.vue'
import { onMounted, reactive, ref, computed, watch } from 'vue'
import { useRoute } from 'vue-router'
import { prepareBatch, batchReview } from '@/utils/batch.js'
import { can } from '@/stores/session.js'
import RequestError from '@/components/common/RequestError.vue'
import { useList } from '@/composables/useList.js'
import DiscussionTable from '@/components/table/DiscussionTable.vue'
import DiscussionDetail from '@/components/table/DiscussionDetail.vue'

const { formError, reportFormError } = useFormError()

const route = useRoute()
const listRoute = route.name
const initialFilters = { status: '', userId: '', isSecret: '', begin: '', end: '' }
const list = useList(messageApi.resource, initialFilters)
const { error, load } = list
const filters = reactive({ ...initialFilters })
const table = ref(null)

/**
 * 应用筛选条件并从第一页查询。
 * @returns {Promise<void>}
 */
function search() {
  Object.assign(list.filters, filters)
  return load(true)
}

/**
 * 恢复初始筛选并查询。
 * @returns {Promise<void>}
 */
function reset() {
  Object.assign(filters, initialFilters)
  return list.reset()
}

/**
 * 切换顶部审核状态分栏并同步筛选条件后查询第一页。
 * @param {number|''} status 状态筛选值，空串表示全部
 * @returns {Promise<void>}
 */
function switchStatus(status) {
  filters.status = status
  Object.assign(list.filters, filters)
  return load(true)
}

const detail = ref(null)
const detailVisible = ref(false)
const replyVisible = ref(false)
const busy = ref(false)
const reply = reactive({ content: '', contentFormat: 0, notifyReply: 0 })

const dialogRequest = useDialogRequest()

/**
 * 打开记录详情。
 * @param {Object} row 当前记录
 * @param {boolean} [replying] 是否进入回复模式
 * @returns {Promise<void>}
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
 * 提交审核状态。
 * @param {Object} row 当前记录
 * @param {number} status 目标状态
 * @returns {Promise<void>}
 */
async function review(row, status) {
  if (busy.value) {
    return
  }
  busy.value = true
  try {
    const payload = await prepareBatch(messageApi.resource, 'messageId', [row])
    await messageApi.review({ ...payload, status })
    ElMessage.success('审核状态已更新')
    await load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    busy.value = false
  }
}

/**
 * 提交留言回复。
 * @returns {Promise<void>}
 */
async function sendReply() {
  if (busy.value) {
    return
  }
  formError.value = ''
  busy.value = true
  try {
    await messageApi.reply(detail.value.messageId, {
      content: reply.content,
      contentFormat: reply.contentFormat,
      notifyReply: reply.notifyReply,
    })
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
 * 确认后删除记录。
 * @param {Object} row 当前记录
 * @returns {Promise<void>}
 */
async function remove(row) {
  if (busy.value) {
    return
  }
  busy.value = true
  try {
    // 1. 删除前确认对象及影响范围。
    await ElMessageBox.confirm('删除这条留言及其全部子回复？删除后无法恢复。', '删除留言', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    busy.value = false
    return
  }
  try {
    // 2. 确认后通过批量接口提交当前记录。
    await messageApi.deleteBatch({ ids: [row.messageId] })
    ElMessage.success('留言已删除')
    await load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    busy.value = false
  }
}
onMounted(() => {
  if (route.query.status === '0') {
    switchStatus(0)
    return
  }
  load()
})

// 从仪表盘进入已缓存的列表时，也应用待审筛选。
watch(() => [route.name, route.query.status], ([name, status]) => {
  if (name === listRoute && status === '0') {
    switchStatus(0)
  }
})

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
      revision: false,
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
