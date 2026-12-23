<script setup>
/**
 * 业务状态标签组件 - 将各类后端数字状态码映射为统一中文文案与语义色调
 * 支持展示状态、启停状态、文章发布、内容审核、友链及邮件订阅等常见后台枚举场景。
 */
import AdminBadge from '@/components/common/AdminBadge.vue'

// 组件入参：value 为状态枚举数字，kind 指定状态字典分类（默认 display）
defineProps({ value: Number, kind: { type: String, default: 'display' } })

// 各业务状态码对应的中文展示文案映射表
const labels = {
  display: { 0: '已隐藏', 1: '展示中' },
  enabled: { 0: '已禁用', 1: '已启用' },
  article: { 0: '草稿', 1: '已发布', 2: '已下架' },
  review: { 0: '待审核', 1: '已通过', 2: '已驳回' },
  link: { 0: '待审核', 1: '展示中', 2: '已下架' },
  subscription: { 0: '待验证', 1: '已订阅', 2: '已退订' },
}

// 各业务状态码对应的 AdminBadge 色调映射表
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
