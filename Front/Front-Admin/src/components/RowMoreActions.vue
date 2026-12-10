<script setup>
import { computed } from 'vue'
import { ElButton, ElDropdown, ElDropdownItem, ElDropdownMenu } from 'element-plus'
import 'element-plus/es/components/button/style/css'
import 'element-plus/es/components/dropdown/style/css'
import AdminIcon from './AdminIcon.vue'

/** 展示表格行的次要操作，沿用各列表的权限检查与处理函数。 */
const props = defineProps({ items: { type: Array, required: true }, disabled: Boolean })
const visibleItems = computed(() => props.items.filter((item) => item.allowed))

function runAction(label) {
  const item = visibleItems.value.find((action) => action.label === label)
  if (!props.disabled && item && !item.disabled) {
    item.run()
  }
}
</script>

<template>
  <el-dropdown
    v-if="visibleItems.length"
    class="row-more-actions"
    trigger="click"
    :disabled="disabled"
    @command="runAction"
  >
    <el-button link :disabled="disabled">
      <AdminIcon name="more" />更多
    </el-button>
    <template #dropdown>
      <el-dropdown-menu>
        <el-dropdown-item
          v-for="item in visibleItems"
          :key="item.label"
          :command="item.label"
          :disabled="item.disabled"
          :class="{ 'danger-text': item.danger && !item.disabled }"
        >{{ item.label }}</el-dropdown-item>
      </el-dropdown-menu>
    </template>
  </el-dropdown>
</template>
