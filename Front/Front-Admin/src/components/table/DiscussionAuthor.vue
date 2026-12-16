<script setup>
import AdminBadge from '@/components/common/AdminBadge.vue'

/** 展示作者昵称及当前有效身份。 */
defineProps({ record: { type: Object, required: true } })
</script>

<template>
  <span class="discussion-author">
    <span>{{ record.author?.nickname || '已删除用户' }}</span>
    <AdminBadge v-if="record.articleAuthor" tone="pink">本文作者</AdminBadge>
    <AdminBadge v-if="record.siteAuthor" tone="teal">本站作者</AdminBadge>
    <AdminBadge v-if="record.siteAdmin" tone="blue">管理员</AdminBadge>
  </span>
</template>

<style scoped>
.discussion-author {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
</style>
