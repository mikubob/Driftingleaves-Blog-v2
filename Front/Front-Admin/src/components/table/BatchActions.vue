<script setup>
import { computed, defineAsyncComponent, onBeforeUnmount, ref, watch } from 'vue'
import { prepareBatch } from '@/utils/batch.js'
import { request } from '@/utils/request.js'
import { Check, Close, Delete, Hide, View, RefreshLeft, Upload, Download, Lock, Unlock, Clock, Bell, BellFilled, Select } from '@element-plus/icons-vue'

const actionIcons = {
  通过: Check, 驳回: Close, 删除: Delete, 永久删除: Delete,
  展示: View, 隐藏: Hide, 启用: Check, 禁用: Close,
  发布: Upload, 下架: Download, 回收: Delete, 恢复: RefreshLeft,
  清理: Delete, 设为待审: Clock, '封禁 IP': Lock, 解封: Unlock,
  订阅: Bell, 激活: Bell, 退订: BellFilled,
}

const BatchBlockDialog = defineAsyncComponent(() => import('@/components/table/BatchBlockDialog.vue'))

/** 根据资源、记录和操作配置显示批量操作；传入选中项时由父页面维护选中状态。 */
const props = defineProps({
  resource: { type: String, required: true },
  idKey: { type: String, required: true },
  rows: { type: Array, required: true },
  table: { type: Object, default: null },
  actions: { type: Array, required: true },
  disabled: Boolean,
  selectedRows: Array,
  selectable: { type: Function, default: () => true },
})
/** 批量操作成功后通知父页面刷新，外部维护选中项时由父页面清除。 */
const emit = defineEmits(['completed', 'clear'])
const tableSelection = ref([])
const selected = computed(() => props.selectedRows ?? tableSelection.value)
const busy = ref(false)
const failures = ref([])
const blockVisible = ref(false)
const blockMounted = ref(false)
const blockAction = ref(null)
const blocked = computed(() => props.disabled || busy.value)
let generation = 0

/**
 * 翻页、筛选或刷新时清空当前页的选择，避免把旧id带到新的查询结果。
 * @returns {void}
 */
function clear() {
  if (props.selectedRows) {
    emit('clear')
    return
  }
  tableSelection.value = []
  props.table?.clearSelection()
}
watch(() => [props.rows, props.disabled], () => {
  generation += 1
  if (!props.selectedRows) {
    clear()
  }
}, { flush: 'post' })
onBeforeUnmount(() => {
  generation += 1
})

/**
 * 处理当前选择。
 * @param {Object[]} rows 记录列表
 * @returns {void}
 */
function select(rows) {
  tableSelection.value = rows
}

/**
 * 检查当前行是否可选。
 * @param {Object} row 当前记录
 * @returns {boolean} 当前行是否可选
 */
function canSelectRow(row) {
  return !blocked.value && props.selectable(row)
}

/**
 * 根据操作类型打开封禁表单或提交批量操作。
 * @param {Object} action 批量操作配置
 * @returns {void}
 */
function choose(action) {
  if (action.block) {
    blockAction.value = action
    blockMounted.value = true
    blockVisible.value = true
    return
  }
  execute(action)
}

/**
 * 提交封禁表单中的附加信息。
 * @param {Object} extra 附加提交字段
 * @returns {Promise<void>}
 */
async function confirmBlock(extra) {
  await execute(blockAction.value, selected.value, extra)
}

/**
 * 批量操作前先读取所有选中记录的版本，再确认操作对象，最后只发送一次批量请求。
 * @param {Object} action 批量操作配置
 * @param {Object[]} [rows] 记录列表
 * @param {Object} [extra] 附加提交字段
 * @returns {Promise<void>}
 */
async function execute(action, rows = selected.value, extra = {}) {
  if (blocked.value || !rows.length) {
    return
  }
  const targets = [...rows]
  if (action.accept && !targets.every(action.accept)) {
    ElMessage.warning(action.invalidMessage)
    return
  }
  const originalGeneration = generation
  busy.value = true
  try {
    // 1. 读取选中记录的版本，列表已刷新时要求重新选择。
    const payload = await prepareBatch(props.resource, props.idKey, targets, action.revision !== false, action.matchDetail)
    if (originalGeneration !== generation) {
      throw new Error('列表已刷新，请重新选择记录。')
    }

    // 2. 展示影响范围，确认后再次检查列表是否刷新。
    let warning = action.warning || ''
    if (action.block) {
      warning += extra.blockedUntil ? ` 封禁至 ${new Date(extra.blockedUntil).toLocaleString()}。` : ' 此次为永久封禁。'
    }
    const target = action.targetLabel || `选中的 ${targets.length} 条记录`
    try {
      await ElMessageBox.confirm(`确认${action.label}${target}？${warning}`, action.label, {
        confirmButtonText: '确认', cancelButtonText: '取消', type: 'warning',
      })
    } catch {
      return
    }
    if (originalGeneration !== generation) {
      throw new Error('列表已刷新，请重新选择记录。')
    }
    // 3. 提交整批请求，逐个展示文件删除失败的结果。
    failures.value = []
    const { data } = await request(`${props.resource}/${action.path}`, {
      method: action.method || 'POST',
      body: { ...payload, ...action.body, ...extra },
    })
    if (action.fileResults) {
      failures.value = data.results.filter((item) => item.code !== 'OK')
      const succeeded = data.results.length - failures.value.length
      if (failures.value.length) {
        ElMessage.warning(`已删除 ${succeeded} 个文件，${failures.value.length} 个失败，请查看下方明细。`)
      } else {
        ElMessage.success(`已删除 ${succeeded} 个文件`)
      }
    } else if (action.targetLabel) {
      ElMessage.success(`${action.label}成功`)
    } else {
      ElMessage.success(`${action.label}成功，共 ${targets.length} 条`)
    }
    blockVisible.value = false
    clear()
    emit('completed')
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    busy.value = false
  }
}

/** 提供表格选中项更新和批量执行入口，行内操作可复用相同流程。 */
defineExpose({ select, selectable: canSelectRow, busy, execute })
</script>

<template>
  <div v-if="actions.length" class="batch-actions">
    <div v-if="!selectedRows || selected.length" class="batch-toolbar" role="group" aria-label="批量操作">
      <span class="batch-count" aria-live="polite">已选 {{ selected.length }} 条</span>
      <el-button
        v-for="action in actions"
        :key="action.path + action.label"
        :type="action.danger ? 'danger' : (action.type || 'primary')"
        plain
        :icon="actionIcons[action.label.replace(/^批量/, '')] || Select"
        :aria-label="action.label"
        :disabled="blocked || !selected.length"
        @click="choose(action)"
      >{{ action.label.replace(/^批量/, '') }}</el-button>
      <el-button v-if="selected.length" plain :icon="Close" :disabled="blocked" @click="clear">取消选择</el-button>
    </div>
    <el-alert v-if="failures.length" type="warning" title="部分文件未删除" :closable="false" show-icon>
      <ul class="batch-failures">
        <li v-for="item in failures" :key="item.id">文件 {{ item.id }}：{{ item.msg }}（{{ item.code }}）</li>
      </ul>
    </el-alert>
    <BatchBlockDialog
      v-if="blockMounted"
      v-model="blockVisible"
      :warning="blockAction?.warning"
      :busy="busy"
      :disabled="!selected.length || disabled"
      @confirm="confirmBlock"
    />
  </div>
</template>

<style scoped>
.batch-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-bottom: 16px;
}
.batch-toolbar .el-button + .el-button { margin-left: 0; }
.batch-toolbar .el-button {
  height: 32px;
  min-height: 32px;
  padding: 4px 8px;
  font-size: 13px;
  background-color: var(--el-bg-color);
}
.batch-toolbar .el-button:not(.is-disabled):hover {
  background-color: var(--el-button-hover-bg-color);
}
.batch-toolbar :deep(.el-button > span) { gap: 4px; }
.batch-toolbar :deep(.el-button .el-icon) { font-size: 16px; }
.batch-toolbar :deep(.el-button .el-icon + span) { margin-left: 4px; }
/* 触屏保留足够的点击高度。 */
@media (pointer: coarse) {
  .batch-toolbar .el-button {
    height: 44px;
    min-height: 44px;
    padding: 8px 12px;
  }
}
.batch-count { color: var(--el-text-color-regular); font-size: 13px; font-variant-numeric: tabular-nums; white-space: nowrap; }
.batch-actions > .el-alert { margin-bottom: 16px; }
.batch-failures { margin: 4px 0; padding-left: 18px; overflow-wrap: anywhere; }
</style>
