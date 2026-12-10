<script setup>
import { ElEmpty } from 'element-plus'
import 'element-plus/es/components/empty/style/css'
import { computed } from 'vue'
import { formatCount, formatTrendDate } from '../format.js'
import { makeTrendOption } from '../chartOptions.js'
import ReportChart from './ReportChart.vue'

/** 按服务端统计周期展示双系列趋势，支持图表与数据表切换。 */
const props = defineProps({
  rows: { type: Array, required: true },
  showTable: Boolean,
})
const periodLabel = computed(() => ({ day: '按日', month: '按月', year: '按年' }[props.rows[0]?.granularity] || '按日'))
</script>

<template>
  <template v-if="rows.length">
    <Transition name="chart-swap" mode="out-in">
      <ReportChart
        v-if="!showTable"
        :option="(palette) => makeTrendOption(rows, palette)"
        :label="`浏览量与新访客，UTC ${periodLabel}统计`"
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
            <tr v-for="row in rows" :key="row.date">
              <td>{{ formatTrendDate(row) }}</td>
              <td>{{ formatCount(row.pageViewCount) }}</td>
              <td>{{ formatCount(row.newVisitorCount) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </Transition>
    <p class="chart-summary">UTC {{ periodLabel }}统计 · 首尾周期仅含所选日期</p>
  </template>
  <el-empty v-else description="暂无趋势数据" :image-size="72" />
</template>
