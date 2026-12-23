<script setup>
/**
 * 操作日志页面 - 提供后台系统审计操作日志的查询、详情查看与清理界面
 * 支持按操作人 ID、操作类型、操作目标、目标 ID、执行结果及起止时间筛选，提供 JSON 操作数据详情弹窗及单条/批量清理功能。
 */
import { useDialogRequest, useLatestRequest, useList } from '@/composables/useList.js'
import * as logApi from '@/api/log.js'
import { onMounted, ref, computed } from 'vue'
import { can } from '@/stores/session.js'
import { formatTime } from '@/utils/format.js'
import ListPager from '@/components/common/ListPager.vue'
import RequestError from '@/components/common/RequestError.vue'
import BatchActions from '@/components/table/BatchActions.vue'
import AdminIcon from '@/components/common/AdminIcon.vue'
import AdminBadge from '@/components/common/AdminBadge.vue'

// 操作日志分页列表状态与筛选条件
const {
  filters, rows, page, pageSize, total, totalPages, loading, error, load, reset, changePage, changePageSize,
} = useList(
  logApi.resource,
  {
    userId: '',
    operationType: '',
    operationTarget: '',
    targetId: '',
    result: '',
    begin: '',
    end: '',
  },
)

// 行删除互斥状态与日志详情弹窗状态
const busy = ref(false)
const detail = ref(null)
const visible = ref(false)

// 操作类型字典列表、快速索引映射及字典加载状态
const operationTypes = ref([])
const operationTypeByCode = computed(() => new Map(operationTypes.value.map((item) => [item.code, item])))
const { run: loadTypes, loading: typesLoading, error: typesError } = useLatestRequest()

// 操作类型码到徽标色调的映射，批量操作使用更醒目的实底同色系
const operationTones = new Map([
  ['create', 'green'],
  ['update', 'blue'],
  ['delete', 'red'],
  ['status', 'cyan'],
  ['review', 'amber'],
  ['restore', 'teal'],
  ['purge', 'burgundy'],
  ['block', 'orange'],
  ['unblock', 'lime'],
  ['grant', 'violet'],
  ['reply', 'pink'],
  ['upload', 'sky'],
  ['sort-order', 'indigo'],
  ['revoke-sessions', 'bronze'],
  ['batch-status', 'strong-cyan'],
  ['batch-review', 'strong-amber'],
  ['batch-restore', 'strong-teal'],
  ['batch-delete', 'strong-red'],
  ['batch-purge', 'strong-burgundy'],
  ['batch-block', 'strong-orange'],
  ['batch-unblock', 'strong-lime'],
])

/**
 * 加载操作类型字典列表
 * 字典查询失败时仅显示顶部重试提示，不影响日志主表正常浏览。
 *
 * @returns {Promise<void>} 操作类型字典查询 Promise
 */
function loadOperationTypes() {
  return loadTypes(logApi.getTypes, ({ data }) => {
    if (!Array.isArray(data)) {
      throw new Error('操作类型响应格式无效')
    }
    operationTypes.value = data
  })
}

/**
 * 根据日志记录中的操作类型码解析对应的中文标签
 * 未匹配到字典项时直接回退显示原始类型码。
 *
 * @param {Object} row 当前日志记录
 * @returns {string} 操作类型中文名称或原始编码
 */
function operationLabel(row) {
  return operationTypeByCode.value.get(row.operationType)?.label ?? row.operationType
}

// 详情弹窗请求控制器，避免快速切换查看不同日志时旧结果覆盖
const dialogRequest = useDialogRequest()

/**
 * 查询并打开指定操作日志的完整详情弹窗
 *
 * @param {Object} row 当前日志行记录
 * @returns {Promise<void>} 详情查询请求 Promise
 */
function view(row) {
  return dialogRequest.run(
    (signal) => logApi.getDetail(row.logId, signal),
    (result) => {
      detail.value = result.data
      visible.value = true
    }
  )
}

/**
 * 二次确认后删除单条操作日志记录
 * 清理动作本身也会由服务端新增一条新的审计日志。
 *
 * @param {Object} row 当前日志行记录
 * @returns {Promise<void>} 删除完成后的 Promise
 */
async function remove(row) {
  if (busy.value) {
    return
  }
  busy.value = true
  try {
    // 1. 删除前确认清理动作并提示将生成新的审计记录
    await ElMessageBox.confirm(
      '清理这条操作日志？本次清理操作会新增一条审计记录。',
      '删除操作日志',
      { confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    busy.value = false
    return
  }
  try {
    // 2. 确认后调用批量删除接口清理单条记录并刷新列表
    await logApi.deleteBatch({ ids: [row.logId] })
    ElMessage.success('记录已删除')
    load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    busy.value = false
  }
}

// 页面挂载时并行加载日志列表与操作类型字典
onMounted(() => {
  load()
  loadOperationTypes()
})

// 批量操作组件、表格引用及按权限生成的批量清理配置
const batch = ref(null)
const batchTable = ref(null)
const batchActions = computed(() => {
  const actions = []
  if (can('sys:log:delete', true)) {
    actions.push({
      label: '批量清理',
      path: 'batch-delete',
      danger: true,
      warning: '所选日志将永久清理，本次清理会保留新的审计记录。',
    })
  }
  return actions
})
</script>

<template>
  <section>
    <div class="page-header">
      <div>
        <h1>操作日志</h1>
      </div>
    </div>
    <el-card class="filter-card" shadow="never">
      <form class="filter-form" @submit.prevent="load(true)">
        <el-input
          v-model="filters.userId"
          aria-label="操作人 ID"
          placeholder="操作人 ID"
          maxlength="100"
          clearable
          pattern="[1-9][0-9]{0,18}"
        />
        <el-select
          v-model="filters.operationType"
          aria-label="操作类型"
          placeholder="全部操作类型"
          :loading="typesLoading"
          filterable
          clearable
        >
          <el-option
            v-for="item in operationTypes"
            :key="item.code"
            :label="item.label"
            :value="item.code"
          />
        </el-select>
        <el-input
          v-model="filters.operationTarget"
          aria-label="操作目标"
          placeholder="操作目标"
          maxlength="100"
          clearable
        />
        <el-input
          v-model="filters.targetId"
          aria-label="目标 ID"
          placeholder="目标 ID"
          maxlength="100"
          clearable
          pattern="[1-9][0-9]{0,18}"
        />
        <el-select v-model="filters.result" aria-label="操作结果" placeholder="全部结果" clearable>
          <el-option label="成功" :value="1" />
          <el-option label="失败" :value="0" />
        </el-select>
        <el-date-picker
          v-model="filters.begin"
          type="datetime"
          aria-label="开始时间"
          placeholder="开始时间（含）"
          value-format="YYYY-MM-DDTHH:mm:ss.SSSZ"
        />
        <el-date-picker
          v-model="filters.end"
          type="datetime"
          aria-label="结束时间"
          placeholder="结束时间（不含）"
          value-format="YYYY-MM-DDTHH:mm:ss.SSSZ"
        />
        <el-button native-type="submit" type="primary">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </form>
    </el-card>
    <RequestError :message="typesError" title="操作类型加载失败" @retry="loadOperationTypes()" />
    <RequestError :message="error" @retry="load()" />
    <el-card shadow="never">
      <div class="card-heading">
        <h2>操作日志列表</h2>
        <el-button class="action-icon-button" aria-label="刷新列表" @click="load()">
          <AdminIcon name="refresh" />
        </el-button>
      </div>
            <BatchActions
        ref="batch" :resource="logApi.resource" id-key="logId"
        :rows="rows" :table="batchTable" :actions="batchActions"
        :disabled="loading || busy || !!error" @completed="load()"
      />
      <el-table
        ref="batchTable"
        @selection-change="batch?.select"
        v-if="!error"
        v-loading="loading || busy || batch?.busy"
        :data="rows"
        row-key="logId"
        border
        stripe
        empty-text="暂无记录"
      >
        <el-table-column v-if="batchActions.length" type="selection" width="48" fixed="left" :selectable="batch?.selectable" />
        <el-table-column prop="logId" label="ID" min-width="100" align="right" show-overflow-tooltip />
        <el-table-column label="操作类型" width="150" align="center">
          <template #default="{ row }">
            <AdminBadge
              :tone="operationTones.get(row.operationType)"
              :title="row.operationType"
            >
              {{ operationLabel(row) }}
            </AdminBadge>
          </template>
        </el-table-column>
        <el-table-column
          prop="operationTarget"
          label="操作目标"
          min-width="160"
          show-overflow-tooltip
        />
        <el-table-column prop="userId" label="操作人 ID" min-width="180" show-overflow-tooltip />
        <el-table-column
          prop="permissionCode"
          label="权限码"
          min-width="220"
          show-overflow-tooltip
        />
        <el-table-column label="结果" width="90">
          <template #default="{ row }">
            <AdminBadge :tone="row.result === 1 ? 'green' : 'red'" dot>
              {{ row.result === 1 ? '成功' : '失败' }}
            </AdminBadge>
          </template>
        </el-table-column>
        <el-table-column label="操作时间" width="180" align="right">
          <template #default="{ row }">{{ formatTime(row.operationTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" align="right" width="150">
          <template #default="{ row }">
            <el-button type="primary" link @click="view(row)">详情</el-button>
            <el-button type="danger" v-if="can('sys:log:delete', true)" link @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <ListPager
        :page="page"
        :page-size="pageSize"
        :total="total"
        :total-pages="totalPages"
        :loading="loading || busy"
        @change="changePage"
        @size-change="changePageSize"
      />
    </el-card>
    <el-dialog v-model="visible" title="操作日志详情" width="760px">
      <el-descriptions v-if="detail" :column="1" border>
        <el-descriptions-item label="日志 ID">{{ detail.logId }}</el-descriptions-item>
        <el-descriptions-item label="操作人 ID">{{ detail.userId ?? '—' }}</el-descriptions-item>
        <el-descriptions-item label="操作类型">
          <AdminBadge :tone="operationTones.get(detail.operationType)" :title="detail.operationType">
            {{ operationLabel(detail) }}
          </AdminBadge>
        </el-descriptions-item>
        <el-descriptions-item label="操作目标">{{ detail.operationTarget }}</el-descriptions-item>
        <el-descriptions-item label="目标 ID">{{ detail.targetId ?? '—' }}</el-descriptions-item>
        <el-descriptions-item label="权限码">{{ detail.permissionCode ?? '—' }}</el-descriptions-item>
        <el-descriptions-item label="结果">
          <AdminBadge :tone="detail.result === 1 ? 'green' : 'red'" dot>
            {{ detail.result === 1 ? '成功' : '失败' }}
          </AdminBadge>
        </el-descriptions-item>
        <el-descriptions-item label="错误摘要">{{ detail.errorMessage ?? '—' }}</el-descriptions-item>
        <el-descriptions-item label="操作 IP">{{ detail.ipAddress ?? '—' }}</el-descriptions-item>
        <el-descriptions-item label="操作时间">
          {{ formatTime(detail.operationTime) }}
        </el-descriptions-item>
        <el-descriptions-item label="操作数据">
          <pre v-if="detail.operationData" class="json-content">{{ JSON.stringify(detail.operationData, null, 2) }}</pre>
          <span v-else>—</span>
        </el-descriptions-item>
      </el-descriptions>
    </el-dialog>
  </section>
</template>
