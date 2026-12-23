<script setup>
/**
 * 列表分页器组件 - 提供管理端表格页统一的总数统计、页码切换与每页条数选择
 * 兼容后端字符串形式的大整数总条数与总页数，支持在审核等场景下保留当前页码避免自动跳页。
 */
import { computed } from 'vue'
import { formatCount } from '@/utils/format.js'

// 组件入参：页码、每页条数、总条数/总页数（字符串防精度丢失）、加载态与保页开关
const props = defineProps({
  page: Number,
  pageSize: Number,
  total: String,
  totalPages: String,
  loading: Boolean,
  preservePage: Boolean,
})

// 对外事件：change 通知父列表切换页码，size-change 通知父列表调整每页条数（通常重置到第一页）
const emit = defineEmits(['change', 'size-change'])

// 计算有效总页数：后端最多允许访问第 100000 页，先用 BigInt 截断再转数字，保留 BIGINT 精度
const pageCount = computed(() => {
  const count = BigInt(props.totalPages)
  const available = Number(count > 100000n ? 100000n : count) || 1
  // 讨论审核等场景需保留当前页，防止删除末页记录后分页组件自动跳回并覆盖列表页码
  return props.preservePage ? Math.max(available, props.page) : available
})
</script>

<template>
  <div class="list-pager">
    <span>共 {{ formatCount(total) }} 条记录</span>
    <el-pagination
      :current-page="page"
      :page-size="pageSize"
      :page-sizes="[10, 15, 20, 50]"
      :page-count="pageCount"
      :pager-count="5"
      :disabled="loading"
      layout="sizes, prev, pager, next, jumper"
      @update:current-page="emit('change', $event)"
      @update:page-size="emit('size-change', $event)"
    />
  </div>
</template>
