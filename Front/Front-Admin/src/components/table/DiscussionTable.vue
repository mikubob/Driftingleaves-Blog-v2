<script setup>
/**
 * 讨论管理通用表格组件 - 统一渲染评论与留言的分页平铺列表及批量操作栏
 * 接收列表组合式状态与操作配置，按 kind 自动适配主键、接口资源路径及特有列，并通过插槽透出行内操作与聚合禁用态。
 */
import * as commentApi from '@/api/comment.js'
import * as messageApi from '@/api/message.js'
import { computed, ref } from 'vue'
import { formatTime } from '@/utils/format.js'
import BatchActions from '@/components/table/BatchActions.vue'
import DiscussionAuthor from '@/components/table/DiscussionAuthor.vue'
import ListPager from '@/components/common/ListPager.vue'
import StatusTag from '@/components/common/StatusTag.vue'
import AdminBadge from '@/components/common/AdminBadge.vue'

// 组件入参：讨论类型（comment / message）、列表状态集合、批量操作定义及父级忙碌态
const props = defineProps({
  kind: { type: String, required: true },
  list: { type: Object, required: true },
  actions: { type: Array, required: true },
  busy: Boolean,
})

// 解构父级传入的分页列表响应式状态与翻页回调
const { rows, page, pageSize, total, totalPages, loading, error, load, changePage, changePageSize } = props.list

// 内部组件引用：批量操作栏实例与 Element Plus 表格实例
const batch = ref(null)
const table = ref(null)

// 按讨论类型派生的业务文案、主键字段、接口资源前缀以及全局交互禁用态
const isMessage = computed(() => props.kind === 'message')
const label = computed(() => isMessage.value ? '留言' : '评论')
const idKey = computed(() => isMessage.value ? 'messageId' : 'commentId')
const resource = computed(() => isMessage.value ? messageApi.resource : commentApi.resource)
const disabled = computed(() => loading.value || props.busy || !!batch.value?.busy)

// 对外暴露聚合禁用状态，供父页面同步禁用筛选区或详情内操作
defineExpose({ disabled })
</script>

<template>
  <el-card shadow="never" class="discussion-table-card">
    <div class="card-heading">
      <h2>{{ label }}列表</h2>
    </div>
    <BatchActions
      ref="batch" :resource="resource" :id-key="idKey" :rows="rows" :table="table" :actions="actions"
      :disabled="loading || busy || !!error" @completed="load()"
    />
    <el-table
      v-if="!error" ref="table" v-loading="disabled" :data="rows"
      :row-key="idKey" border stripe :empty-text="`暂无${label}`" @selection-change="batch?.select"
    >
      <el-table-column v-if="actions.length" type="selection" width="48" :selectable="batch?.selectable" />
      <el-table-column prop="content" :label="`${label}内容`" min-width="240" show-overflow-tooltip />
      <el-table-column label="昵称" width="160">
        <template #default="{ row }"><DiscussionAuthor :record="row" /></template>
      </el-table-column>
      <el-table-column label="回复对象" width="110" show-overflow-tooltip>
        <template #default="{ row }">{{ row.replyTarget?.nickname || (row.parentId ? '已删除用户' : '—') }}</template>
      </el-table-column>
      <el-table-column v-if="!isMessage" prop="articleTitle" label="所属文章" min-width="140" show-overflow-tooltip />
      <el-table-column v-if="isMessage" label="可见性" width="100" align="center">
        <template #default="{ row }">
          <AdminBadge :tone="row.isSecret ? 'violet' : 'teal'">{{ row.isSecret ? '悄悄话' : '公开留言' }}</AdminBadge>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }"><StatusTag :value="row.status" kind="review" /></template>
      </el-table-column>
      <el-table-column label="时间" width="180" align="right">
        <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
      </el-table-column>
      <el-table-column label="操作" :width="isMessage ? 260 : 215" align="right" fixed="right">
        <template #default="{ row }">
          <slot name="actions" :row="row" :disabled="disabled" />
        </template>
      </el-table-column>
    </el-table>
    <ListPager
      preserve-page :page="page" :page-size="pageSize" :total="total" :total-pages="totalPages"
      :loading="disabled" @change="changePage" @size-change="changePageSize"
    />
  </el-card>
</template>

<style scoped>
.discussion-table-card .el-table {
  border-radius: 8px;
}
.discussion-table-card .list-pager {
  justify-content: flex-end;
}
.discussion-table-card :deep(.el-pagination__sizes) {
  min-width: 100px;
}
@media (max-width: 768px) {
  .discussion-table-card :deep(.el-table-fixed-column--right) {
    position: static !important;
  }
  .discussion-table-card :deep(.el-table-fixed-column--right::before) {
    display: none;
  }
}
</style>
