<script setup>
import { useFormError } from '@/composables/useFormError.js'
import { useDialogRequest } from '@/composables/useLatestRequest.js'
import * as visitorApi from '@/api/visitor.js'
import RowMoreActions from '@/components/table/RowMoreActions.vue'
import { onMounted, ref, computed } from 'vue'
import { batchBlock, batchUnblock } from '@/utils/batch.js'
import { can } from '@/stores/session.js'
import { formatCount, formatTime } from '@/utils/format.js'
import { useList } from '@/composables/useList.js'
import ListPager from '@/components/common/ListPager.vue'
import RequestError from '@/components/common/RequestError.vue'
import BatchActions from '@/components/table/BatchActions.vue'
import AdminIcon from '@/components/common/AdminIcon.vue'
import AdminBadge from '@/components/common/AdminBadge.vue'

const { formError, reportFormError } = useFormError()

const {
  filters, rows, page, pageSize, total, totalPages, loading, error, load, reset, changePage, changePageSize,
} = useList(
  visitorApi.resource,
  { country: '', province: '', city: '', isBlocked: '' },
)
const busy = ref(false)
const detail = ref(null)
const detailVisible = ref(false)
const blockVisible = ref(false)
const blockedUntil = ref(null)
const revision = ref('')

/**
 * 检查访客是否仍在封禁期内。
 * @param {Object} row 当前记录
 * @returns {boolean} 封禁是否有效
 */
function isBlocked(row) {
  return (
    row.isBlocked === 1 && (!row.blockedUntil || new Date(row.blockedUntil).getTime() > Date.now())
  )
}

/**
 * 显示当前 IP 封禁状态。
 * @param {Object} row 当前记录
 * @returns {Object} 状态名称和颜色
 */
function blockStatus(row) {
  if (!isBlocked(row)) {
    return { label: '正常', tone: 'green' }
  }
  return { label: 'IP 已封禁', tone: 'red' }
}

/**
 * 有效的 IP 封禁记录要先解封，才能删除。
 * @param {Object} row 当前记录
 * @returns {boolean} 是否允许删除
 */
function canDelete(row) {
  return !isBlocked(row)
}

/**
 * 存在生效中的封禁时沿用原封禁地址，否则使用最近访问的 IP。
 * @param {Object} row 当前记录
 * @returns {string} 目标IP地址
 */
function blockTarget(row) {
  return isBlocked(row) ? row.blockedIpAddress : row.ipAddress
}

const dialogRequest = useDialogRequest()

/**
 * 打开记录详情。
 * @param {Object} row 当前记录
 * @param {boolean} [block] 是否打开封禁表单
 * @returns {Promise<void>}
 */
function view(row, block = false) {
  formError.value = ''
  return dialogRequest.run(
    (signal) => visitorApi.getDetail(row.visitorId, signal),
    (result) => {
      detail.value = result.data
      revision.value = result.revision
      if (block) {
        blockedUntil.value = null
        blockVisible.value = true
      } else {
        detailVisible.value = true
      }
    }
  )
}

/**
 * 提交访客封禁信息。
 * @returns {Promise<void>}
 */
async function block() {
  if (busy.value) {
    return
  }
  formError.value = ''
  // 1. 填写截止时间时必须晚于当前时间。
  if (blockedUntil.value && !(new Date(blockedUntil.value).getTime() > Date.now())) {
    formError.value = '封禁结束时间必须晚于当前时间。'
    return
  }
  busy.value = true
  try {
    // 2. 提交详情版本和统一转换后的截止时间。
    await visitorApi.block({
      items: [{ id: detail.value.visitorId, revision: revision.value }],
      blockedUntil: blockedUntil.value ? new Date(blockedUntil.value).toISOString() : null,
    })
    blockVisible.value = false
    ElMessage.success('已封禁该 IP')
    load()
  } catch (failure) {
    reportFormError(failure)
  } finally {
    busy.value = false
  }
}

/**
 * 执行选中的记录操作。
 * @param {Object} row 当前记录
 * @param {string} operation 操作类型
 * @returns {Promise<void>}
 */
async function action(row, operation) {
  let confirmation
  if (operation === 'delete') {
    if (!canDelete(row)) {
      ElMessage.warning('请先解除该记录的 IP 封禁再删除。')
      return
    }
    confirmation = '删除该访客统计记录？关联浏览明细中的访客 ID 会置空。'
  } else {
    confirmation = `解除本条记录对 ${row.blockedIpAddress} 的封禁？同 IP 的其他封禁仍然有效。`
  }
  if (busy.value) {
    return
  }
  busy.value = true
  try {
    // 1. 确认目标访客和本次操作。
    await ElMessageBox.confirm(confirmation, '管理访客', { confirmButtonText: '确认', cancelButtonText: '取消' })
  } catch {
    busy.value = false
    return
  }
  try {
    // 2. 重新核对详情后再提交，避免操作已变化的记录。
    const result = await visitorApi.getDetail(row.visitorId)
    if (operation === 'unblock' && row.blockedIpAddress !== result.data.blockedIpAddress) {
      throw new Error('封禁地址已变化，请刷新列表后重试。')
    }
    const submit = operation === 'delete' ? visitorApi.deleteBatch : visitorApi.unblock
    await submit({
      items: [{ id: row.visitorId, revision: result.revision }],
    })
    ElMessage.success('操作已完成')
    load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    busy.value = false
  }
}
onMounted(load)

/**
 * 切换顶部封禁状态分栏并立即查询第一页。
 * @param {0|1|''} isBlocked 封禁筛选值，空串表示全部
 * @returns {void}
 */
function switchBlocked(isBlocked) {
  filters.isBlocked = isBlocked
  load(true)
}

const batch = ref(null)
const batchTable = ref(null)
const batchActions = computed(() => {
  const actions = []
  if (can('blog:visitor:block', true)) {
    actions.push({
      label: '批量封禁 IP',
      type: 'warning',
      ...batchBlock,
      block: true,
      accept: (row) => !!blockTarget(row),
      invalidMessage: '所选记录中有访客没有可封禁的 IP。',
      matchDetail: (row, latest) => blockTarget(row) === blockTarget(latest),
      warning: '使用已保存的封禁地址或最近访问 IP。同一 IP 下的访客均无法读取公开内容、评论或留言。',
    })
  }
  if (can('blog:visitor:unblock', true)) {
    actions.push({
      label: '批量解封',
      type: 'success',
      ...batchUnblock,
      accept: isBlocked,
      invalidMessage: '所选记录中包含未封禁或已过期的访客。',
      matchDetail: (row, latest) => row.blockedIpAddress === latest.blockedIpAddress,
      warning: '解除所选记录的封禁。同 IP 的其他封禁仍然有效。',
    })
  }
  if (can('blog:visitor:delete', true)) {
    actions.push({
      label: '批量删除',
      path: 'batch-delete',
      danger: true,
      accept: canDelete,
      invalidMessage: '请先解除所选记录中的有效 IP 封禁。',
      warning: '浏览明细保留，访客关联置空，UV可能减少，PV不变。',
    })
  }
  return actions
})
</script>

<template>
  <section>
    <div class="page-header">
      <div>
        <h1>访客管理</h1>
      </div>
    </div>
    <div class="page-tabs">
      <button
        v-for="tab in [
          { value: '', label: '全部访客' },
          { value: 0, label: '正常访客' },
          { value: 1, label: '已封禁' },
        ]"
        :key="String(tab.value)"
        :class="{ active: filters.isBlocked === tab.value }"
        @click="switchBlocked(tab.value)"
      >
        {{ tab.label }}
      </button>
    </div>
    <el-card class="filter-card" shadow="never">
      <form class="filter-form" @submit.prevent="load(true)">
        <el-input
          v-model="filters.country"
          aria-label="国家"
          placeholder="国家（精确）"
          maxlength="64"
          clearable
        />
        <el-input
          v-model="filters.province"
          aria-label="省份"
          placeholder="省份（精确）"
          maxlength="64"
          clearable
        />
        <el-input
          v-model="filters.city"
          aria-label="城市"
          placeholder="城市（精确）"
          maxlength="64"
          clearable
        />
        <el-button native-type="submit" type="primary">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </form>
    </el-card>
    <RequestError :message="error" @retry="load()" />
    <el-card shadow="never">
      <div class="card-heading">
        <h2>访客列表</h2>
        <div class="heading-actions">
          <span class="muted-text">IP 封禁会影响共用该地址的访客</span>
          <el-button class="action-icon-button" aria-label="刷新列表" @click="load()">
            <AdminIcon name="refresh" />
          </el-button>
        </div>
      </div>
            <BatchActions
        ref="batch" :resource="visitorApi.resource" id-key="visitorId"
        :rows="rows" :table="batchTable" :actions="batchActions"
        :disabled="loading || busy || !!error" @completed="load()"
      />
      <el-table
        ref="batchTable"
        @selection-change="batch?.select"
        v-if="!error"
        v-loading="loading || busy || batch?.busy"
        :data="rows"
        row-key="visitorId"
        border
        stripe
        empty-text="暂无访客"
      >
        <el-table-column v-if="batchActions.length" type="selection" width="48" fixed="left" :selectable="batch?.selectable" />
        <el-table-column prop="ipAddress" label="IP 地址" min-width="160" show-overflow-tooltip />
        <el-table-column prop="country" label="国家" min-width="100" show-overflow-tooltip />
        <el-table-column prop="province" label="省份" min-width="100" show-overflow-tooltip />
        <el-table-column prop="city" label="城市" min-width="100" show-overflow-tooltip />
        <el-table-column label="浏览次数" min-width="100" align="right">
          <template #default="{ row }">{{ formatCount(row.totalViews) }}</template>
        </el-table-column>
        <el-table-column label="本条封禁" width="110" align="center">
          <template #default="{ row }">
            <AdminBadge :tone="blockStatus(row).tone" dot>{{ blockStatus(row).label }}</AdminBadge>
          </template>
        </el-table-column>
        <el-table-column label="首次访问" width="180" align="center">
          <template #default="{ row }">{{ formatTime(row.firstVisitTime) }}</template>
        </el-table-column>
        <el-table-column label="最近访问" width="180" align="center">
          <template #default="{ row }">{{ formatTime(row.lastVisitTime) }}</template>
        </el-table-column>
        <el-table-column label="封禁到期" width="180" align="center">
          <template #default="{ row }">
            <span v-if="!isBlocked(row)">—</span>
            <span v-else-if="row.blockedUntil">{{ formatTime(row.blockedUntil) }}</span>
            <span v-else>永久</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="220" align="right" fixed="right">
          <template #default="{ row }">
            <el-button type="primary" link @click="view(row)">详情</el-button>
            <el-button type="warning" v-if="can('blog:visitor:block', true) && blockTarget(row)" link @click="view(row, true)">
              封禁 IP
            </el-button>
            <RowMoreActions :items="[
              {
                label: '解封',
                allowed: can('blog:visitor:unblock', true) && isBlocked(row),
                run: () => action(row, 'unblock'),
              },
              {
                label: '删除',
                allowed: can('blog:visitor:delete', true),
                run: () => action(row, 'delete'),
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
        :loading="loading || busy"
        @change="changePage"
        @size-change="changePageSize"
      />
    </el-card>
    <el-dialog v-model="detailVisible" title="访客详情" width="680px">
      <el-descriptions v-if="detail" :column="1" border>
        <el-descriptions-item label="访客 ID">{{ detail.visitorId }}</el-descriptions-item>
        <el-descriptions-item label="统计标识">{{ detail.fingerprint }}</el-descriptions-item>
        <el-descriptions-item label="IP 地址">{{ detail.ipAddress || '—' }}</el-descriptions-item>
        <el-descriptions-item v-if="isBlocked(detail) && detail.blockedIpAddress" label="封禁 IP">
          {{ detail.blockedIpAddress }}
        </el-descriptions-item>
        <el-descriptions-item label="地域">
          {{ [detail.country, detail.province, detail.city].filter(Boolean).join(' / ') || '未知' }}
        </el-descriptions-item>
        <el-descriptions-item label="User-Agent">{{ detail.userAgent }}</el-descriptions-item>
        <el-descriptions-item label="浏览次数">{{ formatCount(detail.totalViews) }}</el-descriptions-item>
        <el-descriptions-item label="首次访问">
          {{ formatTime(detail.firstVisitTime) }}
        </el-descriptions-item>
        <el-descriptions-item label="最近访问">
          {{ formatTime(detail.lastVisitTime) }}
        </el-descriptions-item>
        <el-descriptions-item label="本条封禁">
          <AdminBadge :tone="blockStatus(detail).tone" dot>{{ blockStatus(detail).label }}</AdminBadge>
        </el-descriptions-item>
        <el-descriptions-item label="封禁结束">
          {{
            isBlocked(detail)
              ? detail.blockedUntil
                ? formatTime(detail.blockedUntil)
                : '永久'
              : '未封禁'
          }}
        </el-descriptions-item>
      </el-descriptions>
    </el-dialog>
    <el-dialog
      v-model="blockVisible"
      title="封禁 IP"
      width="500px"
      :close-on-click-modal="false"
      :show-close="!busy"
      :close-on-press-escape="!busy"
    >
      <form class="edit-form" @submit.prevent="block">
        <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
        <p v-if="detail" class="muted-text">
          {{ blockTarget(detail) }} 下的访客将无法读取公开内容、发表评论或留言。
        </p>
        <label>
          结束时间（留空为永久）
          <el-date-picker v-model="blockedUntil" type="datetime" placeholder="选择结束时间" />
        </label>
        <div class="dialog-actions">
          <el-button :disabled="busy" @click="blockVisible = false">取消</el-button>
          <el-button type="primary" native-type="submit" :loading="busy" :disabled="!detail || !blockTarget(detail)">确认封禁</el-button>
        </div>
      </form>
    </el-dialog>
  </section>
</template>
