<script setup>
/**
 * 减速滚动数字组件：从旧值平滑计数到新值，接近目标时逐渐停下，并保留 BIGINT 字符串精度。
 */
import { onBeforeUnmount, ref, watch } from 'vue'
import { interpolateCount } from '@/utils/format.js'

const props = defineProps({
  value: {
    type: String,
    required: true
  }
})

const displayNumber = ref('0')
let rafId = 0

function stopAnimation() {
  if (rafId) {
    cancelAnimationFrame(rafId)
    rafId = 0
  }
}

watch(
  () => props.value,
  (nextValue) => {
    stopAnimation()
    const startValue = displayNumber.value
    if (startValue === nextValue) {
      return
    }

    const startTime = performance.now()
    const duration = 520

    const tick = (now) => {
      const progress = Math.max(0, Math.min(1, (now - startTime) / duration))
      // 三次方减速曲线（ease-out）：先快后慢，接近目标值时自然停下。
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

onBeforeUnmount(stopAnimation)
</script>

<template>
  <span class="rolling-number">{{ displayNumber }}</span>
</template>
