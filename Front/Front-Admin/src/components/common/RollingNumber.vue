<script setup>
/**
 * 减速滚动数字组件 - 将统计数值从旧值平滑过渡计数到目标新值
 * 接收纯数字字符串并结合缓动曲线按帧插值，常用于仪表盘核心指标卡片的动态数字展示。
 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { formatCount, interpolateCount } from '@/utils/format.js'

// 组件入参：value 为后端返回的非负整数字符串，空值或非法值时不展示动画
const props = defineProps({
  value: {
    type: String,
    default: null
  }
})

// 当前帧显示的数字字符串与 requestAnimationFrame 句柄
const displayNumber = ref(null)
let rafId = 0

/**
 * 取消正在进行的数字滚动动画
 * 在新数值到达或组件卸载时调用，避免多个动画帧回调相互覆盖。
 *
 * @returns {void}
 */
function stopAnimation() {
  if (rafId) {
    cancelAnimationFrame(rafId)
    rafId = 0
  }
}

// 监听目标值变化并启动三次缓出（ease-out）插值动画
watch(
  () => props.value,
  (nextValue) => {
    // 1. 先终止上一次未完成的滚动动画，并校验输入是否为合法纯数字字符串
    stopAnimation()
    if (typeof nextValue !== 'string' || !/^\d+$/.test(nextValue)) {
      displayNumber.value = null
      return
    }

    // 2. 确定动画起点，与目标值相同时直接落位，无需开启动画帧
    const startValue = displayNumber.value ?? '0'
    if (startValue === nextValue) {
      displayNumber.value = nextValue
      return
    }

    // 3. 在 520ms 内按三次缓出曲线逐帧插值更新显示数字
    displayNumber.value = startValue
    const startTime = performance.now()
    const duration = 520
    const tick = (now) => {
      const progress = Math.max(0, Math.min(1, (now - startTime) / duration))
      if (progress === 1) {
        displayNumber.value = nextValue
        rafId = 0
        return
      }
      const eased = 1 - Math.pow(1 - progress, 3)
      displayNumber.value = interpolateCount(startValue, nextValue, eased)
      rafId = requestAnimationFrame(tick)
    }
    rafId = requestAnimationFrame(tick)
  },
  { immediate: true }
)

// 组件卸载前清理残留动画帧
onBeforeUnmount(stopAnimation)

// 格式化当前显示数值（如千分位或空值兜底）
const formattedText = computed(() => formatCount(displayNumber.value))
</script>

<template>
  <span class="rolling-number">{{ formattedText }}</span>
</template>

<style scoped>
.rolling-number {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-variant-numeric: tabular-nums;
}
</style>
