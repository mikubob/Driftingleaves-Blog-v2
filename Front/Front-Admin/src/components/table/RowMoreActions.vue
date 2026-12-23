<script setup>
/**
 * 表格行次要操作组件 - 根据当前用户权限自动在单链接按钮与“更多”下拉菜单之间切换
 * 自动过滤掉无权限项：仅剩 1 项时直接平铺为链接按钮，多项时收敛进下拉菜单，保持操作列整洁紧凑。
 */
import { computed } from 'vue'
import AdminIcon from '@/components/common/AdminIcon.vue'

// 组件入参：items 为操作配置列表（含 label、allowed、disabled、danger、run），disabled 控制整组禁用
const props = defineProps({ items: { type: Array, required: true }, disabled: Boolean })

// 过滤出当前用户有权执行的可见操作项
const visibleItems = computed(() => props.items.filter((item) => item.allowed))

/**
 * 按操作文案查找并执行对应的行内动作回调
 * 执行前双重校验全局禁用与单项禁用状态，防止异常触发。
 *
 * @param {string} label 被点击操作项的唯一文案标识
 * @returns {void}
 */
function runAction(label) {
  const item = visibleItems.value.find((action) => action.label === label)
  if (!props.disabled && item && !item.disabled) {
    item.run()
  }
}
</script>

<template>
  <el-button
    v-if="visibleItems.length === 1"
    link
    :disabled="disabled || visibleItems[0].disabled"
    :class="{ 'danger-text': visibleItems[0].danger && !disabled && !visibleItems[0].disabled }"
    @click="runAction(visibleItems[0].label)"
  >{{ visibleItems[0].label }}</el-button>
  <el-dropdown
    v-else-if="visibleItems.length > 1"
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
