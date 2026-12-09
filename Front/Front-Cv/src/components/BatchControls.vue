<script setup>
import { nextTick, ref } from 'vue'
import CvIcon from './CvIcon.vue'

/** 分批展示列表，收起时恢复默认条数。 */
const props = defineProps({
  listId: { type: String, required: true },
  title: { type: String, required: true },
  total: { type: Number, required: true },
  batchSize: { type: Number, required: true },
})
const visibleCount = defineModel({ type: Number, required: true })
const moreButton = ref(null)

async function showMore() {
  const firstNewIndex = visibleCount.value
  visibleCount.value = Math.min(firstNewIndex + props.batchSize, props.total)
  await nextTick()
  // 从本次新增的第一条继续阅读，键盘焦点也不会留在列表末尾。
  document.getElementById(props.listId).children[firstNewIndex].focus({ preventScroll: true })
}

async function collapse() {
  visibleCount.value = props.batchSize
  await nextTick()
  moreButton.value.focus()
}
</script>

<template>
  <div v-if="total > batchSize" class="batch-controls no-print">
    <button v-if="visibleCount < total" ref="moreButton" type="button" class="batch-button"
      :aria-controls="listId" :aria-label="`展开更多${title}`" @click="showMore">
      <CvIcon name="chevron-down" />展开更多
    </button>
    <button v-if="visibleCount > batchSize" type="button" class="batch-button"
      :aria-controls="listId" :aria-label="`收起${title}`" @click="collapse">
      <CvIcon name="chevron-up" />收起
    </button>
  </div>
</template>
