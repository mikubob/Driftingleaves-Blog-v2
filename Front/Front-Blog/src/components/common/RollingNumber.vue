<script setup>
/**
 * 减速滚动数字组件 - 将数值变化渲染为平滑递增/递减的缓动计数动画
 * 使用字符串插值保留后端 BIGINT 大数精度，接近目标值时按三次方缓出曲线自然停稳。
 */
import { onBeforeUnmount, ref, watch } from 'vue'
import { interpolateCount } from '@/utils/format.js'

// 组件入参：以字符串形式传入的目标计数值，避免大整数精度丢失
const props = defineProps({
  value: {
    type: String,
    required: true
  }
})

// 当前展示的数字字符串与动画帧句柄
const displayNumber = ref('0')
let rafId = 0

/**
 * 停止正在执行的滚动帧动画并重置句柄
 *
 * @returns {void}
 */
function stopAnimation() {
  if (rafId) {
    cancelAnimationFrame(rafId)
    rafId = 0
  }
}

// 目标值变化时启动 520ms 的三次方缓出计数过渡动画
watch(
  () => props.value,
  (nextValue) => {
    // 1. 中止上一次未完成的动画，若值未变化则直接跳过
    stopAnimation()
    const startValue = displayNumber.value
    if (startValue === nextValue) {
      return
    }

    // 2. 启动逐帧插值计算，按 ease-out 曲线平滑过渡到目标值
    const startTime = performance.now()
    const duration = 520

    const tick = (now) => {
      const progress = Math.max(0, Math.min(1, (now - startTime) / duration))
      const eased = 1 - Math.pow(1 - progress, 3)
      displayNumber.value = interpolateCount(startValue, nextValue, eased)

      if (progress < 1) {
        rafId = requestAnimationFrame(tick)
      } else {
        displayNumber.value = nextValue
        rafId = 0
      }
    }

    rafId = requestAnimationFrame(tick)
  },
  { immediate: true }
)

// 组件卸载前取消尚未结束的动画帧
onBeforeUnmount(stopAnimation)
</script>

<template>
  <span class="rolling-number">{{ displayNumber }}</span>
</template>
