<script setup>
/** 展示作者昵称及当前有效身份。 */
defineProps({ record: { type: Object, required: true } })
</script>

<template>
  <span class="discussion-author">
    <span>{{ record.author?.nickname || '已删除用户' }}</span>
    <span v-if="record.articleAuthor" class="discussion-badge badge-article-author">本文作者</span>
    <span v-if="record.siteAuthor" class="discussion-badge badge-site-author">本站作者</span>
    <span v-if="record.siteAdmin" class="discussion-badge badge-site-admin">管理员</span>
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
  font-size: 11px;
  line-height: 1.8;
  white-space: nowrap;
}
.badge-article-author {
  color: #ac3980;
  background: #fce8f4;
}
.badge-site-author {
  color: #00756b;
  background: #e1f5f0;
}
.badge-site-admin {
  color: #2d66aa;
  background: #e7f0fd;
}
html.dark .badge-article-author {
  color: #efadd6;
  background: rgba(228, 113, 179, 0.16);
}
html.dark .badge-site-author {
  color: #98ddd1;
  background: rgba(79, 189, 170, 0.16);
}
html.dark .badge-site-admin {
  color: var(--admin-blue-badge-text);
  background: var(--admin-blue-badge-bg);
}
</style>
