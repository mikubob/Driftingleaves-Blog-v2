<script setup>
import AdminBadge from '@/components/common/AdminBadge.vue'

defineProps({ value: Number, kind: { type: String, default: 'display' } })
const labels = {
  display: { 0: '已隐藏', 1: '展示中' },
  enabled: { 0: '已禁用', 1: '已启用' },
  article: { 0: '草稿', 1: '已发布', 2: '已下架' },
  review: { 0: '待审核', 1: '已通过', 2: '已驳回' },
  link: { 0: '待审核', 1: '展示中', 2: '已下架' },
  subscription: { 0: '待验证', 1: '已订阅', 2: '已退订' },
}
const tones = {
  display: { 0: 'violet', 1: 'green' },
  enabled: { 0: 'red', 1: 'green' },
  article: { 0: 'amber', 1: 'green', 2: 'bronze' },
  review: { 0: 'amber', 1: 'green', 2: 'red' },
  link: { 0: 'amber', 1: 'green', 2: 'red' },
  subscription: { 0: 'amber', 1: 'green', 2: 'red' },
}
</script>

<template>
  <AdminBadge :tone="tones[kind]?.[value]" dot>
    {{ labels[kind]?.[value] ?? '未知状态' }}
  </AdminBadge>
</template>
