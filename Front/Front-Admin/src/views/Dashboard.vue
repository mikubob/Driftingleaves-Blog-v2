<script setup>
/**
 * 统计仪表盘页面 - 提供后台全站与分站访问数据的可视化概览界面
 * 支持按站点分栏和 UTC 日期区间筛选，展示核心指标卡片、访问趋势、来源占比、文章排行、访客地区分布、待审快捷入口及图表/数据表切换。
 */
import * as analyticsApi from '@/api/analytics.js'
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { can, session } from '@/stores/session.js'
import { allowedPages } from '@/router/navigation.js'
import { formatCount, formatTrendDate, ratio, validStatisticsRange } from '@/utils/format.js'
import RequestError from '@/components/common/RequestError.vue'
import ReportChart from '@/components/chart/ReportChart.vue'
import {
  combineTrendRows,
  makeCategoryGrays,
  makeProvinceOption,
  makeRankingOption,
  makeTrendOption,
} from '@/utils/chartOptions.js'
import { isDark } from '@/utils/theme.js'
import AdminIcon from '@/components/common/AdminIcon.vue'
import RollingNumber from '@/components/common/RollingNumber.vue'

// 统计筛选条件与各类报表响应数据
const filters = reactive({ ...recentRange(7), siteCode: '' })
const overview = ref(null)
const views = ref([])
const visitors = ref([])
const provinces = ref([])
const articles = ref([])
const referers = ref([])
const loading = ref(false)
const error = ref('')

// 各报表卡片的图表/表格视图切换状态与右侧排行维度
const tableView = reactive({ trend: false, composition: false, articles: false, provinces: false, referers: false })
const ranking = ref('provinces')

// 待审事项队列配置，用于统计汇总和生成待审跳转路径
const reviewQueues = [
  { key: 'pendingCommentCount', label: '评论', component: 'content/comment/index', permission: 'blog:comment:review' },
  { key: 'pendingMessageCount', label: '留言', component: 'content/message/index', permission: 'blog:message:review', all: true },
]

// 当前进行中统计请求的取消控制器
let controller

// 合并浏览量与新访客后的趋势序列及粒度标签
const trend = computed(() => combineTrendRows(views.value, visitors.value))
const trendPeriodLabel = computed(
  () => ({ day: '按日', month: '按月', year: '按年' }[trend.value[0]?.granularity] || '按日'),
)

// 使用 BigInt 汇总评论与留言待审总数，避免大数精度丢失
const pendingCount = computed(() => {
  if (!overview.value) {
    return undefined
  }
  return reviewQueues.reduce((total, queue) => total + BigInt(overview.value[queue.key]), 0n).toString()
})

// 按当前账号权限和菜单树解析各待审队列的跳转路径
const reviewPaths = computed(() => {
  const pages = allowedPages(session.menus, session.capabilities)
  return Object.fromEntries(reviewQueues.map((queue) => [
    queue.key,
    can(queue.permission, queue.all) ? pages.find((page) => page.component === queue.component)?.path : undefined,
  ]))
})

// 计算访问来源占比构成，补充长尾“其他来源”并按主题生成灰度色板
const sourceComposition = computed(() => {
  const total = overview.value?.pageViewCount || '0'
  const items = referers.value.map((row) => ({ ...row, label: row.source || '直接访问' }))
  const rankedCount = items.reduce((sum, row) => sum + BigInt(row.pageViewCount), 0n)
  const otherCount = BigInt(total) - rankedCount
  if (items.length && otherCount > 0n) {
    items.push({ source: null, label: '其他来源', pageViewCount: otherCount.toString() })
  }
  // 取总览和已返回来源中的较大值，避免并行统计期间新增的访问把占比推过 100%
  const denominator = otherCount >= 0n ? total : rankedCount.toString()
  const colors = makeCategoryGrays(items.length, isDark.value)
  return items.map((row, index) => ({ ...row, percent: ratio(row.pageViewCount, denominator), color: colors[index] }))
})

/**
 * 计算包含当天在内的最近 N 天 UTC 自然日区间
 *
 * @param {number} days 最近天数（含今天）
 * @returns {{ begin: string, end: string }} YYYY-MM-DD 格式的起止日期对象
 */
function recentRange(days) {
  const now = Date.now()
  return {
    begin: new Date(now - (days - 1) * 86400000).toISOString().slice(0, 10),
    end: new Date(now).toISOString().slice(0, 10),
  }
}

/**
 * 保留当前站点筛选并切换到指定的快捷天数区间
 *
 * @param {number} days 快捷区间天数（如 7 或 30）
 * @returns {void}
 */
function selectRecentRange(days) {
  Object.assign(filters, recentRange(days))
  load()
}

/**
 * 判断当前筛选日期是否与指定快捷天数区间完全一致
 *
 * @param {number} days 快捷区间天数
 * @returns {boolean} 当前区间匹配时返回 true
 */
function isRecentRange(days) {
  const { begin, end } = recentRange(days)
  return filters.begin === begin && filters.end === end
}

/**
 * 按当前站点和日期区间并发加载仪表盘总览及各项统计报表
 * 每次查询前先取消旧请求并校验区间合法性，全部响应校验通过后再整体写入视图。
 *
 * @returns {Promise<void>} 统计数据加载完成后的 Promise
 */
async function load() {
  controller?.abort()
  controller = null
  loading.value = false
  error.value = ''
  // 1. 校验日期区间有效性，避免无效查询打断正在加载的报表
  if (!validStatisticsRange(filters.begin, filters.end)) {
    error.value = '请选择有效的开始和结束日期，单次最多查询 10 年。'
    return
  }
  const current = new AbortController()
  controller = current
  loading.value = true
  try {
    // 2. 并行拉取同一组筛选条件下的全部统计接口，并丢弃过期请求结果
    const results = await analyticsApi.getDashboard(filters, current.signal)
    if (controller !== current) {
      return
    }
    // 3. 校验所有报表结构合法后再整体刷新页面，避免混合不同查询的结果
    if (!results[0].data || !results.slice(1).every((result) => Array.isArray(result.data))) {
      throw new Error('统计数据加载异常，请刷新页面后重试。')
    }
    overview.value = results[0].data
    views.value = results[1].data
    visitors.value = results[2].data
    provinces.value = results[3].data
    articles.value = results[4].data
    referers.value = results[5].data
  } catch (failure) {
    if (controller === current && failure.name !== 'AbortError') {
      error.value = failure.message
    }
  } finally {
    if (controller === current) {
      loading.value = false
    }
  }
}

/**
 * 重置筛选条件为最近 7 天和全部站点，并重新加载报表
 *
 * @returns {void}
 */
function resetQuery() {
  Object.assign(filters, recentRange(7))
  filters.siteCode = ''
  load()
}

/**
 * 切换顶部站点分栏并重新加载统计报表
 *
 * @param {string} siteCode 站点编码，空字符串表示全部站点
 * @returns {void}
 */
function switchSite(siteCode) {
  filters.siteCode = siteCode
  load()
}

/**
 * 切换指定统计卡片的图表视图与数据表格视图
 *
 * @param {string} key 报表视图标识
 * @returns {void}
 */
function toggleTableView(key) {
  tableView[key] = !tableView[key]
}

// 挂载时加载默认报表，组件卸载时中止未完成请求
onMounted(load)
onBeforeUnmount(() => {
  controller?.abort()
  controller = null
})
</script>

<template>
  <section>
    <div class="page-header">
      <div>
        <h1>
          你好，{{ session.user?.nickname }}
          <span class="greeting-dot">.</span>
        </h1>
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
        :aria-pressed="filters.siteCode === tab.value"
        @click="switchSite(tab.value)"
      >
        {{ tab.label }}
      </button>
    </div>
    <el-card class="filter-card" shadow="never">
      <form class="filter-form" @submit.prevent="load">
        <span class="filter-label">统计区间</span>
        <div class="date-presets" role="group" aria-label="快捷日期">
          <el-button :aria-pressed="isRecentRange(7)" @click="selectRecentRange(7)">近 7 天</el-button>
          <el-button :aria-pressed="isRecentRange(30)" @click="selectRecentRange(30)">近 30 天</el-button>
        </div>
        <el-date-picker
          v-model="filters.begin"
          type="date"
          aria-label="开始日期 UTC"
          placeholder="开始日期"
          value-format="YYYY-MM-DD"
          @change="load"
        />
        <span class="muted-text">至</span>
        <el-date-picker
          v-model="filters.end"
          type="date"
          aria-label="结束日期 UTC"
          placeholder="结束日期"
          value-format="YYYY-MM-DD"
          @change="load"
        />
        <el-button type="primary" native-type="submit" :loading="loading">更新报表</el-button>
        <span class="muted-text">UTC 自然日 · 单次最多 10 年</span>
      </form>
    </el-card>
    <RequestError :message="error" title="统计报表暂不可用" retry-label="重置查询条件" @retry="resetQuery" />
    <div v-if="!error" v-loading="loading" class="report-content" :aria-busy="loading">
      <div class="stats-grid">
        <article class="stat-card">
          <h2 class="stat-heading"><span class="stat-icon"><AdminIcon name="chart" /></span>区间浏览量（PV）</h2>
          <strong class="stat-value"><RollingNumber :value="overview?.pageViewCount" /></strong>
        </article>
        <article class="stat-card">
          <h2 class="stat-heading"><span class="stat-icon"><AdminIcon name="user" /></span>区间访客数（UV）</h2>
          <strong class="stat-value"><RollingNumber :value="overview?.visitorCount" /></strong>
          <p class="stat-detail">新访客 {{ formatCount(overview?.newVisitorCount) }}</p>
        </article>
        <article class="stat-card" :class="{ 'has-pending': pendingCount && pendingCount !== '0' }">
          <h2 class="stat-heading"><span class="stat-icon"><AdminIcon name="chat" /></span>待审事项</h2>
          <strong class="stat-value"><RollingNumber :value="pendingCount" /></strong>
          <div class="stat-detail">
            <template v-for="queue in reviewQueues" :key="queue.key">
              <router-link
                v-if="reviewPaths[queue.key]"
                :to="{ path: reviewPaths[queue.key], query: { status: '0' } }"
                :aria-label="`审核${queue.label}，待审 ${formatCount(overview?.[queue.key])} 条`"
              >{{ queue.label }} {{ formatCount(overview?.[queue.key]) }}</router-link>
              <span v-else>{{ queue.label }} {{ formatCount(overview?.[queue.key]) }}</span>
            </template>
          </div>
        </article>
        <article class="stat-card">
          <h2 class="stat-heading"><span class="stat-icon"><AdminIcon name="document" /></span>公开文章</h2>
          <strong class="stat-value"><RollingNumber :value="overview?.publishedArticleCount" /></strong>
          <p class="stat-detail">
            <span>文章 {{ formatCount(overview?.articleCount) }}</span>
            <span>评论 {{ formatCount(overview?.commentCount) }}</span>
            <span>留言 {{ formatCount(overview?.messageCount) }}</span>
          </p>
        </article>
      </div>
      <div class="charts-grid is-primary">
        <el-card shadow="never">
          <div class="card-heading">
            <h2>访问趋势</h2>
            <div v-if="trend.length" class="card-heading-actions">
              <span class="chart-legend"><i></i>浏览量</span>
              <span class="chart-legend is-visitors"><i></i>新访客</span>
              <button
                type="button"
                class="chart-view-toggle"
                :aria-pressed="tableView.trend"
                @click="toggleTableView('trend')"
              >{{ tableView.trend ? '返回图表' : '查看数据' }}</button>
            </div>
          </div>
          <template v-if="trend.length">
            <Transition name="chart-swap" mode="out-in">
              <ReportChart
                v-if="!tableView.trend"
                :option="(palette) => makeTrendOption(trend, palette)"
                :label="`浏览量与新访客，UTC ${trendPeriodLabel}统计`"
              />
              <div v-else class="chart-table-pane">
                <table class="data-table">
                  <thead>
                    <tr>
                      <th>日期（UTC）</th>
                      <th>浏览量</th>
                      <th>新访客</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr v-for="row in trend" :key="row.date">
                      <td>{{ formatTrendDate(row) }}</td>
                      <td>{{ formatCount(row.pageViewCount) }}</td>
                      <td>{{ formatCount(row.newVisitorCount) }}</td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </Transition>
            <p class="chart-summary">UTC {{ trendPeriodLabel }}统计 · 首尾周期仅含所选日期</p>
          </template>
          <el-empty v-else description="暂无趋势数据" :image-size="72" />
        </el-card>
        <el-card shadow="never">
          <div class="card-heading">
            <h2>访问来源占比</h2>
            <button
              v-if="sourceComposition.length"
              type="button"
              class="chart-view-toggle"
              :aria-pressed="tableView.composition"
              @click="toggleTableView('composition')"
            >{{ tableView.composition ? '返回图表' : '查看数据' }}</button>
          </div>
          <template v-if="sourceComposition.length">
            <Transition name="chart-swap" mode="out-in">
              <div v-if="!tableView.composition" class="composition-pane">
                <div class="composition-track" aria-hidden="true">
                  <span
                    v-for="item in sourceComposition"
                    :key="item.source"
                    :style="{ flexBasis: `${item.percent}%`, backgroundColor: item.color }"
                  ></span>
                </div>
                <ul class="composition-list">
                  <li v-for="item in sourceComposition" :key="item.source">
                    <span class="composition-name" :title="item.label">
                      <i :style="{ backgroundColor: item.color }"></i>{{ item.label }}
                    </span>
                    <strong>{{ item.percent }}%</strong>
                  </li>
                </ul>
              </div>
              <div v-else class="chart-table-pane">
                <table class="data-table">
                  <thead><tr><th>来源</th><th>浏览量</th><th>占比</th></tr></thead>
                  <tbody>
                    <tr v-for="item in sourceComposition" :key="item.source">
                      <td>{{ item.label }}</td>
                      <td>{{ formatCount(item.pageViewCount) }}</td>
                      <td>{{ item.percent }}%</td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </Transition>
            <p class="chart-summary">浏览量最高的来源占 {{ sourceComposition[0].percent }}%</p>
          </template>
          <el-empty v-else description="暂无来源数据" :image-size="72" />
        </el-card>
      </div>
      <div class="charts-grid">
        <el-card shadow="never">
          <div class="card-heading">
            <h2>文章访问排行</h2>
            <div class="card-heading-actions">
              <span class="muted-text">区间内 · 全部博客文章</span>
              <button
                v-if="articles.length"
                type="button"
                class="chart-view-toggle"
                :aria-pressed="tableView.articles"
                @click="toggleTableView('articles')"
              >
                {{ tableView.articles ? '返回图表' : '查看数据' }}
              </button>
            </div>
          </div>
          <template v-if="articles.length">
            <Transition name="chart-swap" mode="out-in">
              <ReportChart
                v-if="!tableView.articles"
                :option="(palette) => makeRankingOption(articles, articles.map((row) => row.title), palette)"
                label="文章访问排行柱状图"
              />
              <div v-else class="chart-table-pane">
                <el-table :data="articles">
                  <el-table-column type="index" label="#" width="48" />
                  <el-table-column
                    prop="title"
                    label="文章标题"
                    min-width="180"
                    show-overflow-tooltip
                  />
                  <el-table-column label="浏览量" width="108" align="right">
                    <template #default="{ row }">{{ formatCount(row.pageViewCount) }}</template>
                  </el-table-column>
                </el-table>
              </div>
            </Transition>
          </template>
          <el-empty v-else description="暂无文章访问数据" :image-size="72" />
        </el-card>
        <el-card shadow="never">
          <div class="card-heading">
            <div class="ranking-options" role="group" aria-label="排行维度">
              <button type="button" class="chart-view-toggle" :aria-pressed="ranking === 'provinces'" @click="ranking = 'provinces'">访客地区</button>
              <button type="button" class="chart-view-toggle" :aria-pressed="ranking === 'referers'" @click="ranking = 'referers'">访问来源</button>
            </div>
            <button
              v-if="(ranking === 'provinces' ? provinces : referers).length"
              type="button"
              class="chart-view-toggle"
              :aria-pressed="tableView[ranking]"
              @click="toggleTableView(ranking)"
            >{{ tableView[ranking] ? '返回图表' : '查看数据' }}</button>
          </div>
          <template v-if="ranking === 'provinces'">
            <template v-if="provinces.length">
              <Transition name="chart-swap" mode="out-in">
                <ReportChart
                  v-if="!tableView.provinces"
                  :option="(palette) => makeProvinceOption(provinces, palette)"
                  label="访客省份分布环形图"
                />
                <div v-else class="chart-table-pane">
                  <table class="data-table">
                    <thead><tr><th>省份</th><th>访客数</th></tr></thead>
                    <tbody>
                      <tr v-for="province in provinces" :key="province.province || 'unknown'">
                        <td>{{ province.province || '未知' }}</td>
                        <td>{{ formatCount(province.visitorCount) }}</td>
                      </tr>
                    </tbody>
                  </table>
                </div>
              </Transition>
            </template>
            <el-empty v-else description="暂无地域数据" :image-size="72" />
          </template>
          <template v-else>
            <template v-if="referers.length">
              <Transition name="chart-swap" mode="out-in">
                <ReportChart
                  v-if="!tableView.referers"
                  :option="(palette) => makeRankingOption(referers, referers.map((row) => row.source || '直接访问'), palette)"
                  label="访问来源排行柱状图"
                />
                <div v-else class="chart-table-pane">
                  <el-table :data="referers">
                    <el-table-column type="index" label="#" width="48" />
                    <el-table-column label="来源域名" min-width="180" show-overflow-tooltip>
                      <template #default="{ row }">{{ row.source || '直接访问' }}</template>
                    </el-table-column>
                    <el-table-column label="浏览量" width="100" align="right">
                      <template #default="{ row }">{{ formatCount(row.pageViewCount) }}</template>
                    </el-table-column>
                    <el-table-column label="访客数" width="100" align="right">
                      <template #default="{ row }">{{ formatCount(row.visitorCount) }}</template>
                    </el-table-column>
                  </el-table>
                </div>
              </Transition>
            </template>
            <el-empty v-else description="暂无来源数据" :image-size="72" />
          </template>
        </el-card>
      </div>
    </div>
  </section>
</template>
