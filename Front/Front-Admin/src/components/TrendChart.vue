<script setup>
import { ElEmpty } from 'element-plus'
import 'element-plus/es/components/empty/style/css'
import { computed } from 'vue'
import { formatCount, formatTrendDate } from '../format.js'
import { makeTrendOption } from '../chartOptions.js'
import ReportChart from './ReportChart.vue'
/** 按服务端统计周期展示趋势，支持在图表与数据表之间切换。 */
const props = defineProps({
  rows: { type: Array, default: () => [] },
  valueKey: String,
  label: String,
  color: String,
  showTable: { type: Boolean, default: false },
})
const option = computed(() => makeTrendOption(props.rows, props.valueKey, props.label, props.color))
const periodLabel = computed(() => ({ day: '按日', month: '按月', year: '按年' }[props.rows[0]?.granularity] || '按日'))
</script>

<template>
  <div v-if="rows.length" class="trend-chart">
    <p class="trend-period">{{ periodLabel }}统计 · 首尾周期仅含所选日期</p>
    <Transition name="chart-swap" mode="out-in">
      <ReportChart
        v-if="!showTable"
        :option="option"
        :label="`${label}，UTC ${periodLabel}统计`"
      />
      <div v-else class="chart-table-pane">
        <table class="data-table">
          <thead>
            <tr>
              <th>日期（UTC）</th>
              <th>{{ label }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in rows" :key="row.date">
              <td>{{ formatTrendDate(row) }}</td>
              <td>{{ formatCount(row[valueKey]) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </Transition>
  </div>
  <el-empty v-else description="暂无趋势数据" :image-size="70" />
</template>

<style scoped>
.trend-period { margin-bottom: 8px; color: var(--el-text-color-secondary); font-size: 12px; }
</style>
