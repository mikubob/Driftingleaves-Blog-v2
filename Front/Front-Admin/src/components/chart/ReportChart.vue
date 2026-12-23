<script setup>
/**
 * 统计图表组件 - 基于 ECharts 封装管理端通用的响应式数据图表容器
 * 按需注册柱状图、折线图与饼图能力，自动跟随主题配色变化与容器尺寸调整重绘，并在组件卸载时释放实例与监听。
 */
import { onBeforeUnmount, onMounted, ref, watchPostEffect } from 'vue'
import * as echarts from 'echarts/core'
import { BarChart, LineChart, PieChart } from 'echarts/charts'
import { GridComponent, LegendComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import { isDark } from '@/utils/theme.js'

// 注册管理端报表所需的 ECharts 图表类型、通用组件与 Canvas 渲染器
echarts.use([
  BarChart,
  LineChart,
  PieChart,
  GridComponent,
  LegendComponent,
  TooltipComponent,
  CanvasRenderer,
])

// 组件入参：option 为接收主题色板并返回 ECharts 配置的函数，label 为无障碍读屏标签
const props = defineProps({ option: { type: Function, required: true }, label: String })

// 图表挂载容器与运行时实例引用
const element = ref(null)
let chart
let observer

/**
 * 按当前明暗主题刷新图表配置
 * 从文档根节点读取实时主题 CSS 变量并构建色板，交由调用方生成最新 ECharts 配置并全量替换。
 *
 * @returns {void}
 */
function updateOption() {
  if (!chart) {
    return
  }
  // 1. 读取当前主题的 CSS 颜色变量
  const styles = getComputedStyle(document.documentElement)

  /**
   * 读取单个管理端主题色变量值
   *
   * @param {string} name 颜色变量名（不含 --admin- 前缀）
   * @returns {string} 去除首尾空白后的色值字符串
   */
  function token(name) {
    return styles.getPropertyValue(`--admin-${name}`).trim()
  }

  // 2. 以最新配色全量替换图表配置，避免切换主题后残留旧颜色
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
  // 1. 初始化 ECharts 实例并建立响应式重绘副作用
  chart = echarts.init(element.value)
  // 选项函数可能复用同一引用，直接通过 watchPostEffect 追踪其内部读取的数据与主题状态
  watchPostEffect(updateOption)

  // 2. 监听容器尺寸变化，仅在宽高实际改变时触发重绘
  observer = new ResizeObserver(() => {
    if (!chart) {
      return
    }
    // 首次观察也会触发回调，尺寸未变化时跳过 resize，避免中断入场动画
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
  // 组件卸载时断开尺寸监听并销毁图表实例，防止内存泄漏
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
