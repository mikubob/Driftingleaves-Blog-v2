<script setup>
/**
 * 列表展开与收起
 * 分批增加可见条数，收起时恢复初始数量。
 */
import { nextTick, ref } from 'vue'
import CvIcon from './CvIcon.vue'

const props = defineProps({
  listId: { type: String, required: true },
  title: { type: String, required: true },
  total: { type: Number, required: true },
  batchSize: { type: Number, required: true }
})
const visibleCount = defineModel({ type: Number, required: true })
const moreButton = ref(null)

/**
 * 展开下一批条目并将焦点移至新增内容。
 * @returns {Promise<void>} 新条目已获得焦点
 */
async function showMore() {
  // 1. 记录首个新增条目的位置，最后一批不超过列表总数。
  const firstNewIndex = visibleCount.value
  visibleCount.value = Math.min(firstNewIndex + props.batchSize, props.total)
  // 2. 等待列表更新后再移动键盘焦点，保持滚动位置。
  await nextTick()
  document.getElementById(props.listId)?.children[firstNewIndex]?.focus({ preventScroll: true })
}

/**
 * 收起列表并恢复展开按钮的键盘焦点。
 * @returns {Promise<void>} 展开按钮已获得焦点
 */
async function collapse() {
  visibleCount.value = props.batchSize
  await nextTick()
  moreButton.value?.focus()
}
</script>

<template>
  <div v-if="total > batchSize" class="batch-controls no-print">
    <button
      v-if="visibleCount < total"
      ref="moreButton"
      type="button"
      class="batch-button"
      :aria-controls="listId"
      :aria-label="`展开更多${title}`"
      @click="showMore"
    >
      <CvIcon name="chevron-down" />展开更多
    </button>
    <button
      v-if="visibleCount > batchSize"
      type="button"
      class="batch-button"
      :aria-controls="listId"
      :aria-label="`收起${title}`"
      @click="collapse"
    >
      <CvIcon name="chevron-up" />收起
    </button>
  </div>
</template>
