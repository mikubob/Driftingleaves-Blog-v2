<script setup>
/**
 * 文章管理页面 - 提供后台文章列表查询、状态发布与回收站管理界面
 * 支持按关键词、状态、分类、标签、可见性与作者筛选，提供文章详情预览、单条与批量发布/下架/回收/恢复/永久删除及按权限控制操作入口。
 */
import { useLatestRequest, useList } from '@/composables/useList.js'
import { batchStatus } from '@/utils/batch.js'
import * as articleApi from '@/api/article.js'
import * as categoryApi from '@/api/category.js'
import * as tagApi from '@/api/tag.js'
import RowMoreActions from '@/components/table/RowMoreActions.vue'
import { computed, defineAsyncComponent, onActivated, onDeactivated, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { can } from '@/stores/session.js'
import { formatCount, formatTime } from '@/utils/format.js'
import ListPager from '@/components/common/ListPager.vue'
import RequestError from '@/components/common/RequestError.vue'
import BatchActions from '@/components/table/BatchActions.vue'
import StatusTag from '@/components/common/StatusTag.vue'
import AdminBadge from '@/components/common/AdminBadge.vue'
import AdminIcon from '@/components/common/AdminIcon.vue'

// 异步加载文章正文 Markdown 预览组件
const MarkdownPreview = defineAsyncComponent(() => import('@/components/media/MarkdownPreview.vue'))

// 路由实例与文章分页列表状态
const route = useRoute()
const router = useRouter()
const {
  filters, rows, page, pageSize, total, totalPages, loading, error, load, reset, changePage, changePageSize,
} = useList(
  articleApi.resource,
  {
    keyword: '',
    status: '',
    visibility: '',
    categoryId: '',
    tagId: '',
    authorId: '',
    trash: 0,
  },
)

// 筛选字典选项、文章详情弹窗状态与行操作互斥标记
const categories = ref([])
const tags = ref([])
const detail = ref(null)
const detailVisible = ref(false)
const selectedArticle = ref(null)
const {
  run: loadDetail,
  cancel: cancelDetail,
  loading: detailLoading,
  error: detailError,
} = useLatestRequest()
const busy = ref(false)

// 当前是否处于回收站视图
const trash = computed(() => filters.trash === 1)

/**
 * 切换文章列表与回收站视图
 * 同步修改 trash 筛选值并重置到第一页重新加载。
 *
 * @param {0|1} value 0 表示全部文章，1 表示回收站
 * @returns {void}
 */
function switchTrash(value) {
  filters.trash = value
  load(true)
}

/**
 * 打开文章详情弹窗并查询完整正文
 * 切换查看不同文章时自动取消前一次未完成请求，避免旧正文覆盖当前详情。
 *
 * @param {Object} row 当前文章行记录
 * @returns {Promise<void>} 详情查询请求 Promise
 */
function view(row) {
  selectedArticle.value = row
  detail.value = null
  detailVisible.value = true
  return loadDetail(
    (signal) => articleApi.getDetail(row.articleId, signal),
    (result) => {
      detail.value = result.data
    },
  )
}

/**
 * 关闭文章详情弹窗并取消进行中的详情查询请求
 *
 * @returns {void}
 */
function closeDetail() {
  cancelDetail()
  detailVisible.value = false
}

// 页面被 KeepAlive 停用时关闭详情弹窗，避免切回时残留旧弹层
onDeactivated(closeDetail)

/**
 * 执行单篇文章的状态流转或回收站操作
 * 支持发布、下架、移入回收站、恢复与永久删除，执行前均弹窗确认操作范围。
 *
 * @param {Object} row 当前文章行记录
 * @param {'publish'|'unpublish'|'recycle'|'restore'|'purge'} operation 操作类型标识
 * @returns {Promise<void>} 操作完成后的 Promise
 */
async function action(row, operation) {
  // 1. 构造确认文案，永久删除时额外提醒关联内容不可恢复
  const titles = {
    publish: '发布文章',
    unpublish: '下架文章',
    recycle: '移入回收站',
    restore: '恢复文章',
    purge: '永久删除文章',
  }
  let prompt = `确认${titles[operation]}「${row.title}」？`
  if (operation === 'purge') {
    prompt += '正文、评论和点赞将被彻底删除，无法恢复。'
  }
  if (busy.value) {
    return
  }
  busy.value = true
  try {
    // 2. 弹窗二次确认，取消时直接复位状态
    await ElMessageBox.confirm(prompt, titles[operation], {
      confirmButtonText: '确认',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    busy.value = false
    return
  }
  try {
    // 3. 按操作类型调用状态更新或回收站管理接口并刷新列表
    const ids = [row.articleId]
    if (operation === 'publish' || operation === 'unpublish') {
      await articleApi.updateStatus({ ids, status: operation === 'publish' ? 1 : 2 })
    } else {
      await articleApi.manageTrash(operation, ids)
    }
    ElMessage.success(`${titles[operation]}成功`)
    load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    busy.value = false
  }
}

// KeepAlive 重新激活时刷新文章列表，确保编辑页返回后数据同步
onActivated(() => load())

// 分类与标签筛选下拉选项请求状态
const { run: queryOptions, loading: optionsLoading, error: optionsError } = useLatestRequest()

/**
 * 加载文章筛选所需的分类和标签下拉选项
 * 按权限并发拉取；加载失败时不影响文章列表展示，允许单独重试。
 *
 * @returns {Promise<void>} 筛选项加载请求 Promise
 */
function loadOptions() {
  return queryOptions(
    (signal) =>
      Promise.all([
        can('blog:category:query') ? categoryApi.getOptionsList(signal) : [],
        can('blog:tag:query') ? tagApi.getOptionsList(signal) : []
      ]),
    ([categoryOptions, tagOptions]) => {
      categories.value = categoryOptions
      tags.value = tagOptions
    }
  )
}

// 非 KeepAlive 模式下挂载时主动加载列表，并同步拉取筛选选项
onMounted(() => {
  if (!route.meta.keepAlive) {
    load()
  }
  loadOptions()
})

// 批量操作组件与表格引用
const batch = ref(null)
const batchTable = ref(null)

// 根据当前是否处于回收站及账号权限动态生成可用批量操作列表
const batchActions = computed(() => {
  const actions = []
  // 1. 常规文章列表：按权限装配批量发布、批量下架与批量回收
  if (!trash.value && can('blog:article:publish')) {
    actions.push({
      label: '批量发布',
      type: 'success',
      ...batchStatus,
      body: { status: 1 },
    })
  }
  if (!trash.value && can('blog:article:publish')) {
    actions.push({
      label: '批量下架',
      type: 'warning',
      ...batchStatus,
      body: { status: 2 },
      accept: (row) => row.status !== 0,
      invalidMessage: '草稿不能直接下架，请只选择已发布或已下架的文章。',
    })
  }
  if (!trash.value && can('blog:article:delete')) {
    actions.push({
      label: '批量回收',
      path: 'batch-recycle',
      danger: true,
    })
  }
  // 2. 回收站视图：按权限装配批量恢复与批量永久删除
  if (trash.value && can('blog:article:restore')) {
    actions.push({
      label: '批量恢复',
      type: 'success',
      path: 'batch-restore',
    })
  }
  if (trash.value && can('blog:article:delete') && can('blog:article:purge')) {
    actions.push({
      label: '批量永久删除',
      path: 'batch-permanent-delete',
      danger: true,
      warning: '正文、全部评论和点赞将被彻底删除，无法恢复。',
    })
  }
  return actions
})
</script>

<template>
  <section>
    <div class="page-header">
      <div>
        <h1>文章管理</h1>
      </div>
      <el-button
        v-if="can('blog:article:create')"
        type="primary"
        @click="router.push({ name: 'article-editor' })"
      >
        <AdminIcon name="plus" />
        写文章
      </el-button>
    </div>
    <div class="page-tabs">
      <button :class="{ active: !trash }" @click="switchTrash(0)">全部文章</button>
      <button :class="{ active: trash }" @click="switchTrash(1)">
        <AdminIcon name="delete" />
        回收站
      </button>
    </div>
    <el-card class="filter-card" shadow="never">
      <form class="filter-form" @submit.prevent="load(true)">
        <el-input
          v-model="filters.keyword"
          aria-label="文章关键词"
          placeholder="搜索文章标题或摘要"
          maxlength="100"
          clearable
        >
          <template #prefix><AdminIcon name="search" /></template>
        </el-input>
        <el-select v-model="filters.status" aria-label="文章状态" placeholder="全部状态" clearable>
          <el-option label="草稿" :value="0" />
          <el-option label="已发布" :value="1" />
          <el-option label="已下架" :value="2" />
        </el-select>
        <el-select
          v-if="can('blog:category:query')"
          v-model="filters.categoryId"
          :loading="optionsLoading"
          :disabled="!!optionsError"
          aria-label="分类"
          placeholder="全部分类"
          filterable
          clearable
        >
          <el-option
            v-for="item in categories"
            :key="item.categoryId"
            :value="item.categoryId"
            :label="item.categoryName"
          />
        </el-select>
        <el-select
          v-if="can('blog:tag:query')"
          v-model="filters.tagId"
          :loading="optionsLoading"
          :disabled="!!optionsError"
          aria-label="标签"
          placeholder="全部标签"
          filterable
          clearable
        >
          <el-option
            v-for="item in tags"
            :key="item.tagId"
            :value="item.tagId"
            :label="item.tagName"
          />
        </el-select>
        <el-select
          v-model="filters.visibility"
          aria-label="可见性"
          placeholder="全部可见性"
          clearable
        >
          <el-option label="公开" :value="1" />
          <el-option label="私密" :value="2" />
        </el-select>
        <el-input
          v-model="filters.authorId"
          aria-label="作者 ID"
          placeholder="作者 ID"
          pattern="[1-9][0-9]{0,18}"
          clearable
        />
        <el-button type="primary" native-type="submit">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </form>
      <div v-if="optionsError" role="alert">
        筛选选项加载失败，{{ optionsError }}
        <el-button link @click="loadOptions">重试</el-button>
      </div>
    </el-card>
    <RequestError :message="error" @retry="load()" />
    <el-card shadow="never">
      <div class="card-heading">
        <h2>
          {{ trash ? '回收站' : '文章列表' }}
          <span class="heading-count">{{ formatCount(total) }}</span>
        </h2>
        <el-button class="action-icon-button" aria-label="刷新文章" @click="load()">
          <AdminIcon name="refresh" />
        </el-button>
      </div>
            <BatchActions
        ref="batch" :resource="articleApi.resource" id-key="articleId"
        :rows="rows" :table="batchTable" :actions="batchActions"
        :disabled="loading || busy || !!error" @completed="load()"
      />
      <el-table
        ref="batchTable"
        @selection-change="batch?.select"
        v-if="!error"
        v-loading="loading || busy || batch?.busy"
        :data="rows"
        row-key="articleId"
        border
        stripe
        empty-text="这里还没有文章"
      >
        <el-table-column v-if="batchActions.length" type="selection" width="48" fixed="left" :selectable="batch?.selectable" />
        <el-table-column label="文章" min-width="290">
          <template #default="{ row }">
            <button class="table-title" @click="view(row)">{{ row.title }}</button>
            <AdminBadge v-if="row.isTop" class="article-pin" tone="cyan">置顶</AdminBadge>
            <p class="table-secondary">
              {{ row.author?.nickname }}
              <span>·</span>
              {{ row.category?.categoryName || '未分类' }}
              <span>·</span>
              <AdminBadge :tone="row.visibility === 1 ? 'teal' : 'violet'">
                {{ row.visibility === 1 ? '公开' : '私密' }}
              </AdminBadge>
            </p>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }"><StatusTag :value="row.status" kind="article" /></template>
        </el-table-column>
        <el-table-column label="阅读量" width="90" align="right">
          <template #default="{ row }">{{ formatCount(row.viewCount) }}</template>
        </el-table-column>
        <el-table-column label="点赞数" width="90" align="right">
          <template #default="{ row }">{{ formatCount(row.likeCount) }}</template>
        </el-table-column>
        <el-table-column label="评论数" width="90" align="right">
          <template #default="{ row }">{{ formatCount(row.commentCount) }}</template>
        </el-table-column>
        <el-table-column label="更新时间" width="175" align="right">
          <template #default="{ row }">{{ formatTime(row.updateTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" align="right" min-width="235" fixed="right">
          <template #default="{ row }">
            <el-button v-if="can('blog:article:query')" type="primary" link @click="view(row)">
              详情
            </el-button>
            <el-button
              type="primary"
              v-if="!trash && can('blog:article:update')"
              link
              @click="router.push({ name: 'article-editor', params: { id: row.articleId } })"
            >
              编辑
            </el-button>
            <RowMoreActions :items="[
              {
                label: row.status === 1 ? '下架' : '发布',
                allowed: !trash && can('blog:article:publish'),
                run: () => action(row, row.status === 1 ? 'unpublish' : 'publish'),
              },
              {
                label: '回收',
                allowed: !trash && can('blog:article:delete'),
                run: () => action(row, 'recycle'),
                danger: true,
              },
              {
                label: '恢复',
                allowed: trash && can('blog:article:restore'),
                run: () => action(row, 'restore'),
              },
              {
                label: '永久删除',
                allowed: trash && can('blog:article:delete') && can('blog:article:purge'),
                run: () => action(row, 'purge'),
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
    <el-dialog
      v-model="detailVisible"
      title="文章详情"
      width="min(960px, 94vw)"
      destroy-on-close
      @close="closeDetail"
    >
      <div v-loading="detailLoading" class="article-detail" :aria-busy="detailLoading">
        <p v-if="detailLoading" role="status">正在加载文章详情…</p>
        <RequestError :message="detailError" @retry="view(selectedArticle)" />
        <template v-if="detail">
          <h2>{{ detail.title }}</h2>
          <el-descriptions :column="1" border>
            <el-descriptions-item label="文章 ID">{{ detail.articleId }}</el-descriptions-item>
            <el-descriptions-item label="作者">
              {{ detail.author?.nickname }}（ID：{{ detail.authorId }}）
            </el-descriptions-item>
            <el-descriptions-item label="状态">
              <StatusTag :value="detail.status" kind="article" />
              <AdminBadge v-if="detail.deletedAt" tone="red">回收站</AdminBadge>
              <AdminBadge v-if="detail.isTop" tone="cyan">置顶</AdminBadge>
            </el-descriptions-item>
            <el-descriptions-item label="可见性">
              <AdminBadge :tone="detail.visibility === 1 ? 'teal' : 'violet'">
                {{ detail.visibility === 1 ? '公开' : '私密' }}
              </AdminBadge>
            </el-descriptions-item>
            <el-descriptions-item label="分类">{{ detail.category?.categoryName || '未分类' }}</el-descriptions-item>
            <el-descriptions-item label="标签">
              <template v-if="detail.tags.length">
                <AdminBadge v-for="tag in detail.tags" :key="tag.tagId">{{ tag.tagName }}</AdminBadge>
              </template>
              <span v-else>无标签</span>
            </el-descriptions-item>
            <el-descriptions-item label="URL 标识">{{ detail.slug }}</el-descriptions-item>
            <el-descriptions-item label="文章类型">
              <AdminBadge :tone="{ 1: 'teal', 2: 'sky', 3: 'indigo' }[detail.articleType]">
                {{ { 1: '原创', 2: '转载', 3: '翻译' }[detail.articleType] }}
              </AdminBadge>
            </el-descriptions-item>
            <el-descriptions-item v-if="detail.originalUrl" label="原文地址">{{ detail.originalUrl }}</el-descriptions-item>
            <el-descriptions-item v-if="detail.coverUrl" label="封面地址">{{ detail.coverUrl }}</el-descriptions-item>
            <el-descriptions-item label="摘要"><span class="article-summary">{{ detail.summary || '暂无摘要' }}</span></el-descriptions-item>
            <el-descriptions-item label="允许评论">{{ detail.allowComment ? '是' : '否' }}</el-descriptions-item>
            <el-descriptions-item label="阅读 / 点赞 / 评论">
              {{ formatCount(detail.viewCount) }} / {{ formatCount(detail.likeCount) }} / {{ formatCount(detail.commentCount) }}
            </el-descriptions-item>
            <el-descriptions-item label="创建时间">{{ formatTime(detail.createTime) }}</el-descriptions-item>
            <el-descriptions-item label="更新时间">{{ formatTime(detail.updateTime) }}</el-descriptions-item>
            <el-descriptions-item label="首次发布时间">{{ formatTime(detail.publishTime) }}</el-descriptions-item>
            <el-descriptions-item v-if="detail.deletedAt" label="回收时间">{{ formatTime(detail.deletedAt) }}</el-descriptions-item>
          </el-descriptions>
          <h3>文章正文</h3>
          <MarkdownPreview v-if="detail.markdownContent" :markdown="detail.markdownContent" />
          <el-empty v-else description="暂无正文" :image-size="60" />
        </template>
      </div>
      <template #footer>
        <el-button @click="closeDetail">关闭</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.article-detail {
  min-height: 120px;
  overflow-wrap: anywhere;
}
.article-detail :deep(.el-descriptions__label) {
  width: 145px;
}
.article-pin,
.article-detail :deep(.status-tag + .status-tag) {
  margin-left: 6px;
}
.article-summary {
  white-space: pre-wrap;
}
</style>
