<script setup>
import { onBeforeUnmount, onMounted, ref, watchPostEffect } from 'vue'
import * as echarts from 'echarts/core'
import { BarChart, LineChart, PieChart } from 'echarts/charts'
import { GridComponent, LegendComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import { isDark } from '@/utils/theme.js'

echarts.use([
  BarChart,
  LineChart,
  PieChart,
  GridComponent,
  LegendComponent,
  TooltipComponent,
  CanvasRenderer,
])

/** 复用旧管理端的图表引擎，随容器尺寸变化重绘，卸载时释放实例和监听。 */
const props = defineProps({ option: { type: Function, required: true }, label: String })
const element = ref(null)
let chart
let observer

/**
 * 按当前主题更新图表。
 * @returns {void}
 */
function updateOption() {
  if (!chart) {
    return
  }
  // 1. 读取当前主题的颜色变量。
  const styles = getComputedStyle(document.documentElement)
  /**
   * 读取图表使用的主题色。
   * @param {string} name 颜色变量名
   * @returns {string} 主题色值
   */
  function token(name) {
    return styles.getPropertyValue(`--admin-${name}`).trim()
  }
  // 2. 用新配色替换整份配置，避免残留旧主题颜色。
  chart.setOption(props.option({
    surface: token('card'),
    border: token('border'),
    grid: token('chart-grid'),
    dark: isDark.value,
    text: token('text-1'),
    secondary: token('text-2'),
    muted: token('text-3'),
    accent: token('accent'),
  }), true)
}

onMounted(() => {
  chart = echarts.init(element.value)
  // 选项函数可能复用同一引用，直接追踪它读取的图表数据和主题。
  watchPostEffect(updateOption)
  observer = new ResizeObserver(() => {
    if (!chart) {
      return
    }
    // 首次观察也会回调，尺寸未变时重绘会中断 ECharts 的入场动画。
    if (
      chart.getWidth() !== element.value.clientWidth ||
      chart.getHeight() !== element.value.clientHeight
    ) {
      chart.resize()
    }
  })
  observer.observe(element.value)
})

onBeforeUnmount(() => {
  observer?.disconnect()
  chart?.dispose()
  chart = undefined
})
</script>

<template>
  <div ref="element" class="report-chart" role="img" :aria-label="label" />
</template>

<style scoped>
.report-chart {
  width: 100%;
  height: var(--report-height);
  min-width: 0;
}
</style>
