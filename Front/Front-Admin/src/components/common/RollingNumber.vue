<script setup>
/**
 * 减速滚动数字组件：从旧值平滑计数到新值，接近目标时逐渐停下。
 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { formatCount, interpolateCount } from '@/utils/format.js'

const props = defineProps({
  value: {
    type: String,
    default: null
  }
})

const displayNumber = ref(null)
let rafId = 0

/**
 * 取消数字滚动动画。
 * @returns {void}
 */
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
    if (typeof nextValue !== 'string' || !/^\d+$/.test(nextValue)) {
      displayNumber.value = null
      return
    }
    const startValue = displayNumber.value ?? '0'
    if (startValue === nextValue) {
      displayNumber.value = nextValue
      return
    }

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

onBeforeUnmount(stopAnimation)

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
