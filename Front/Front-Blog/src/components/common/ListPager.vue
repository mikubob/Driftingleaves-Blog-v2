<script setup>
/**
 * 列表分页器组件 - 基于接口分页元信息渲染中文翻页控件
 * 仅在总页数大于 1 时显示，翻页后通过 change 事件交由父页面更新路由查询参数或列表状态。
 */
import { computed } from 'vue'
import zhCn from 'element-plus/es/locale/lang/zh-cn'

// 组件入参：后端返回的分页对象（含 page、pageSize、totalPages）
const props = defineProps({ data: { type: Object, required: true } })

// 组件事件：用户切换页码时派发目标页码
defineEmits(['change'])

// 规范化后的总页数：先用 BigInt 截断至接口页数上限，避免超大数值直接转 Number 丢失精度
const pageCount = computed(() => {
  const count = BigInt(props.data.totalPages)
  return Number(count > 100000n ? 100000n : count) || 1
})
</script>

<template>
  <nav v-if="pageCount > 1" class="v2-pager" aria-label="分页">
    <ElConfigProvider :locale="zhCn">
      <ElPagination
        :current-page="data.page"
        :page-size="data.pageSize"
        :page-count="pageCount"
        :pager-count="5"
        layout="prev, pager, next"
        background
        @update:current-page="$emit('change', $event)"
      />
    </ElConfigProvider>
  </nav>
</template>
