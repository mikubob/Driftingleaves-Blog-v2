<script setup>
import { computed } from 'vue'
import { badgeColors } from '@/utils/badgeColors.js'

const props = defineProps({
  tone: String,
  dot: Boolean,
})

const badgeStyle = computed(() => {
  if (!Object.hasOwn(badgeColors, props.tone)) {
    return undefined
  }
  const [lightText, lightBackground, darkText, darkBackground] = badgeColors[props.tone]
  return {
    '--badge-light-text': lightText,
    '--badge-light-background': lightBackground,
    '--badge-dark-text': darkText,
    '--badge-dark-background': darkBackground,
  }
})
</script>

<template>
  <span class="status-tag" :class="{ 'admin-badge--colored': badgeStyle }" :style="badgeStyle">
    <i v-if="dot" aria-hidden="true"></i>
    <slot />
  </span>
</template>

<style scoped>
.admin-badge--colored {
  color: var(--badge-light-text);
  background: var(--badge-light-background);
  border-color: color-mix(in srgb, currentColor 30%, var(--badge-light-background));
}

:global(html.dark .admin-badge--colored) {
  color: var(--badge-dark-text);
  background: var(--badge-dark-background);
  border-color: color-mix(in srgb, currentColor 30%, var(--badge-dark-background));
}
</style>
