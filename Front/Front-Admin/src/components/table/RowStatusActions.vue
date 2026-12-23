<script setup>
/**
 * 表格行内状态切换按钮组件 - 复用批量操作配置为单行渲染合法的状态流转入口
 * 自动剔除与当前行状态一致的无效操作并去掉「批量」前缀，点击时直接委托 BatchActions 的 execute 执行二次确认与请求。
 */
import { computed } from 'vue'

// 组件入参：当前行数据、列表批量操作配置、BatchActions 实例引用、确认文案对象名及禁用态
const props = defineProps({
  row: { type: Object, required: true },
  actions: { type: Array, required: true },
  batch: { type: Object, default: null },
  targetLabel: { type: String, default: '这条记录' },
  disabled: Boolean,
})

// 筛选出不同于当前行状态的目标状态操作，改写为行内单条文案以便复用批量提交逻辑
const actions = computed(() => props.actions.flatMap((action) => {
  const targetStatus = action.path === 'batch-status' ? action.body?.status : action.targetStatus
  if (targetStatus === undefined || targetStatus === props.row.status) {
    return []
  }
  return [{ ...action, label: action.label.replace(/^批量/, ''), targetLabel: props.targetLabel }]
}))
</script>

<template>
  <el-button
    v-for="action in actions"
    :key="action.path + action.label"
    :type="action.type || 'primary'"
    :disabled="disabled || !batch || batch.busy"
    link
    @click="batch.execute(action, [row])"
  >{{ action.label }}</el-button>
</template>
