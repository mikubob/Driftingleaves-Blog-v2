<script setup>
/**
 * 浏览记录页面 - 提供后台全站页面访问明细的查询、详情查看与清理界面
 * 支持按站点分栏、访客 ID、用户 ID、文章 ID、页面路径、来源地址与访问时间范围筛选，提供完整访问元数据详情弹窗及单条/批量清理操作。
 */
import * as pageViewApi from '@/api/pageView.js'
import { onMounted, ref, computed } from 'vue'
import { can } from '@/stores/session.js'
import { formatTime } from '@/utils/format.js'
import { useList } from '@/composables/useList.js'
import ListPager from '@/components/common/ListPager.vue'
import RequestError from '@/components/common/RequestError.vue'
import BatchActions from '@/components/table/BatchActions.vue'
import AdminIcon from '@/components/common/AdminIcon.vue'
import AdminBadge from '@/components/common/AdminBadge.vue'

// 站点编码对应的中文标签与徽标色调映射
const siteLabels = { home: '主页', blog: '博客', cv: '简历' }
const siteTones = { home: 'teal', blog: 'blue', cv: 'violet' }

// 浏览记录分页列表与筛选状态
const {
  filters, rows, page, pageSize, total, totalPages, loading, error, load, reset, changePage, changePageSize,
} = useList(
  pageViewApi.resource,
  {
    visitorId: '',
    userId: '',
    articleId: '',
    siteCode: '',
    pagePath: '',
    referer: '',
    begin: '',
    end: '',
  },
)

// 行删除锁与明细详情弹窗状态
const busy = ref(false)
const detail = ref(null)
const visible = ref(false)

/**
 * 打开单条浏览记录的详情弹窗
 *
 * @param {Object} row 当前浏览记录行数据
 * @returns {void}
 */
function view(row) {
  detail.value = row
  visible.value = true
}

/**
 * 二次确认后删除单条浏览明细记录
 * 删除会影响按日期区间统计的 PV/UV 报表，但不会扣减文章历史累计阅读数。
 *
 * @param {Object} row 当前浏览记录行数据
 * @returns {Promise<void>} 删除完成后的 Promise
 */
async function remove(row) {
  if (busy.value) {
    return
  }
  busy.value = true
  try {
    // 1. 删除前提示对统计报表和文章累计阅读数的影响范围并等待确认
    await ElMessageBox.confirm(
      '删除这条浏览明细？日期范围内的报表将同步变化，文章累计阅读数不回退。',
      '删除浏览记录',
      { confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    busy.value = false
    return
  }
  try {
    // 2. 确认后调用批量删除接口清理单条记录并刷新列表
    await pageViewApi.deleteBatch({ ids: [row.viewId] })
    ElMessage.success('记录已删除')
    load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    busy.value = false
  }
}

onMounted(load)

/**
 * 切换顶部站点分栏并重置到第一页重新查询
 *
 * @param {string} siteCode 站点编码，空字符串表示全部站点
 * @returns {void}
 */
function switchSite(siteCode) {
  filters.siteCode = siteCode
  load(true)
}

// 批量操作组件、表格引用及按权限生成的批量清理配置
const batch = ref(null)
const batchTable = ref(null)
const batchActions = computed(() => {
  const actions = []
  if (can('blog:view:delete', true)) {
    actions.push({
      label: '批量清理',
      path: 'batch-delete',
      danger: true,
      warning: '清理会影响基于明细的PV/UV报表，不扣减文章累计阅读数。',
    })
  }
  return actions
})
</script>

<template>
  <section>
    <div class="page-header">
      <div>
        <h1>浏览记录</h1>
      </div>
    </div>
    <div class="page-tabs">
      <button
        v-for="tab in [
          { value: '', label: '全部站点' },
          { value: 'home', label: '主页' },
          { value: 'blog', label: '博客' },
          { value: 'cv', label: '简历' },
        ]"
        :key="tab.value"
        :class="{ active: filters.siteCode === tab.value }"
        @click="switchSite(tab.value)"
      >
        {{ tab.label }}
      </button>
    </div>
    <el-card class="filter-card" shadow="never">
      <form class="filter-form" @submit.prevent="load(true)">
        <el-input
          v-model="filters.visitorId"
          aria-label="访客 ID"
          placeholder="访客 ID"
          maxlength="100"
          clearable
          pattern="[1-9][0-9]{0,18}"
        />
        <el-input
          v-model="filters.userId"
          aria-label="用户 ID"
          placeholder="用户 ID"
          maxlength="100"
          clearable
          pattern="[1-9][0-9]{0,18}"
        />
        <el-input
          v-model="filters.articleId"
          aria-label="文章 ID"
          placeholder="文章 ID"
          maxlength="100"
          clearable
          pattern="[1-9][0-9]{0,18}"
        />
        <el-input
          v-model="filters.pagePath"
          aria-label="页面路径（精确）"
          placeholder="页面路径（精确）"
          maxlength="2048"
          clearable
        />
        <el-input
          v-model="filters.referer"
          aria-label="来源地址"
          placeholder="来源地址"
          maxlength="2048"
          clearable
        />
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
    <RequestError :message="error" @retry="load()" />
    <el-card shadow="never">
      <div class="card-heading">
        <h2>浏览记录列表</h2>
        <el-button class="action-icon-button" aria-label="刷新列表" @click="load()">
          <AdminIcon name="refresh" />
        </el-button>
      </div>
            <BatchActions
        ref="batch" :resource="pageViewApi.resource" id-key="viewId"
        :rows="rows" :table="batchTable" :actions="batchActions"
        :disabled="loading || busy || !!error" @completed="load()"
      />
      <el-table
        ref="batchTable"
        @selection-change="batch?.select"
        v-if="!error"
        v-loading="loading || busy || batch?.busy"
        :data="rows"
        row-key="viewId"
        border
        stripe
        empty-text="暂无记录"
      >
        <el-table-column v-if="batchActions.length" type="selection" width="48" fixed="left" :selectable="batch?.selectable" />
        <el-table-column label="站点" width="90" align="center">
          <template #default="{ row }">
            <AdminBadge :tone="siteTones[row.siteCode]">{{ siteLabels[row.siteCode] || row.siteCode }}</AdminBadge>
          </template>
        </el-table-column>
        <el-table-column label="页面标题" min-width="240" show-overflow-tooltip>
          <template #default="{ row }">{{ row.pageTitle || '—' }}</template>
        </el-table-column>
        <el-table-column prop="pagePath" label="页面路径" min-width="220" show-overflow-tooltip />
        <el-table-column label="访客 IP" width="170" show-overflow-tooltip>
          <template #default="{ row }">{{ row.ipAddress || '—' }}</template>
        </el-table-column>
        <el-table-column label="来源" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">{{ row.referer || '—' }}</template>
        </el-table-column>
        <el-table-column label="浏览时间" width="180" align="right">
          <template #default="{ row }">{{ formatTime(row.viewTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="150" align="right" fixed="right">
          <template #default="{ row }">
            <el-button type="primary" link @click="view(row)">详情</el-button>
            <el-button type="danger" v-if="can('blog:view:delete', true)" link @click="remove(row)">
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
        :loading="loading || busy"
        @change="changePage"
        @size-change="changePageSize"
      />
    </el-card>
    <el-dialog v-model="visible" title="浏览记录详情" width="760px">
      <el-descriptions v-if="detail" :column="1" border>
        <el-descriptions-item label="记录 ID">{{ detail.viewId }}</el-descriptions-item>
        <el-descriptions-item label="访客 ID">{{ detail.visitorId || '—' }}</el-descriptions-item>
        <el-descriptions-item label="用户 ID">{{ detail.userId || '—' }}</el-descriptions-item>
        <el-descriptions-item label="文章 ID">{{ detail.articleId || '—' }}</el-descriptions-item>
        <el-descriptions-item label="页面标题">{{ detail.pageTitle || '—' }}</el-descriptions-item>
        <el-descriptions-item label="站点">
          <AdminBadge :tone="siteTones[detail.siteCode]">{{ siteLabels[detail.siteCode] || detail.siteCode }}</AdminBadge>
        </el-descriptions-item>
        <el-descriptions-item label="页面路径">{{ detail.pagePath }}</el-descriptions-item>
        <el-descriptions-item label="来源">{{ detail.referer || '—' }}</el-descriptions-item>
        <el-descriptions-item label="IP 地址">{{ detail.ipAddress || '—' }}</el-descriptions-item>
        <el-descriptions-item label="User-Agent">{{ detail.userAgent || '—' }}</el-descriptions-item>
        <el-descriptions-item label="访问时间">
          {{ formatTime(detail.viewTime) }}
        </el-descriptions-item>
      </el-descriptions>
    </el-dialog>
  </section>
</template>
