<script setup>
/**
 * 讨论作者身份展示组件 - 渲染评论或留言发布者昵称及其有效身份徽章
 * 账号注销或缺失时回退显示「已删除用户」，并按标记叠加本文作者、本站作者与管理员身份标签。
 */
import AdminBadge from '@/components/common/AdminBadge.vue'

// 组件入参：record 为包含 author 及各类作者/管理员身份标记的讨论记录对象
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
