<script setup>
/** 展示作者昵称及当前有效身份。 */
defineProps({ record: { type: Object, required: true } })
</script>

<template>
  <span class="discussion-author">
    <span>{{ record.author?.nickname || '已删除用户' }}</span>
    <span v-if="record.articleAuthor" class="discussion-badge">本文作者</span>
    <span v-if="record.siteAuthor" class="discussion-badge">本站作者</span>
    <span v-if="record.siteAdmin" class="discussion-badge">管理员</span>
  </span>
</template>

<style scoped>
.discussion-author {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.discussion-badge {
  padding: 0 8px;
  border-radius: 8px;
  color: var(--admin-text-2);
  background: var(--admin-hover);
  font-size: 11px;
  line-height: 1.8;
  white-space: nowrap;
}
</style>
