<script setup>
/**
 * 批量操作栏组件 - 提供列表页统一的多选计数、批量操作按钮组与二次确认执行流程
 * 支持列表刷新时自动清空选择与代次校验、按需懒加载 IP 批量封禁弹窗、文件部分删除失败明细展示，并对外暴露给行内单条操作复用。
 */
import { computed, defineAsyncComponent, onBeforeUnmount, ref, watch } from 'vue'
import { prepareBatch } from '@/utils/batch.js'
import { request } from '@/utils/request.js'
import { Check, Close, Delete, Hide, View, RefreshLeft, Upload, Download, Lock, Unlock, Clock, Bell, BellFilled, Select } from '@element-plus/icons-vue'

// 按钮文案关键词到 Element Plus 图标的映射表
const actionIcons = {
  通过: Check, 驳回: Close, 删除: Delete, 永久删除: Delete,
  展示: View, 隐藏: Hide, 启用: Check, 禁用: Close,
  发布: Upload, 下架: Download, 回收: Delete, 恢复: RefreshLeft,
  清理: Delete, 设为待审: Clock, '封禁 IP': Lock, 解封: Unlock,
  订阅: Bell, 激活: Bell, 退订: BellFilled,
}

// 批量封禁弹窗仅在访客封禁等场景实际触发时按需异步加载
const BatchBlockDialog = defineAsyncComponent(() => import('@/components/table/BatchBlockDialog.vue'))

// 组件入参：资源前缀、主键字段名、当前页数据、表格实例、操作配置列表及可选行判定函数
const props = defineProps({
  resource: { type: String, required: true },
  idKey: { type: String, required: true },
  rows: { type: Array, required: true },
  table: { type: Object, default: null },
  actions: { type: Array, required: true },
  disabled: Boolean,
  selectable: { type: Function, default: () => true },
})

// 对外事件：completed 在批量请求执行成功后通知父页面重新拉取列表
const emit = defineEmits(['completed'])

// 多选记录、执行忙碌态、文件批量删除失败明细、封禁弹窗状态及列表代次计数
const selected = ref([])
const busy = ref(false)
const failures = ref([])
const blockVisible = ref(false)
const blockMounted = ref(false)
const blockAction = ref(null)
const blocked = computed(() => props.disabled || busy.value)
let generation = 0

/**
 * 清空当前已选记录及表格勾选状态
 * 在翻页、筛选、列表刷新或批量操作完成后调用，避免旧页记录 ID 串入新结果集。
 *
 * @returns {void}
 */
function clear() {
  selected.value = []
  props.table?.clearSelection()
}

// 列表数据或禁用态变化时递增代次并清空旧勾选，防止跨页误操作
watch(() => [props.rows, props.disabled], () => {
  generation += 1
  clear()
}, { flush: 'post' })

// 组件卸载时递增代次，使仍在等待确认框的旧异步流程感知失效
onBeforeUnmount(() => {
  generation += 1
})

/**
 * 同步表格多选事件回传的选中记录数组
 *
 * @param {Object[]} rows 当前表格勾选的行数据列表
 * @returns {void}
 */
function select(rows) {
  selected.value = rows
}

/**
 * 判断指定表格行是否允许被勾选
 * 当处于忙碌/禁用状态时不响应勾选，否则交由外部传入的 selectable 规则判定。
 *
 * @param {Object} row 当前表格行数据
 * @returns {boolean} 是否允许勾选该行
 */
function canSelectRow(row) {
  return !blocked.value && props.selectable(row)
}

/**
 * 响应工具栏按钮点击，按操作配置分发到封禁弹窗或直接执行批量提交
 *
 * @param {Object} action 被点击的批量操作配置项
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
 * 接收封禁弹窗提交的到期时间参数并继续执行批量封禁
 *
 * @param {Object} extra 封禁弹窗附带的提交字段（如 blockedUntil）
 * @returns {Promise<void>} 批量封禁执行结果
 */
async function confirmBlock(extra) {
  await execute(blockAction.value, selected.value, extra)
}

/**
 * 执行批量操作主流程（含前置条件校验、二次确认与统一请求提交）
 * 行内单条操作也可显式传入单元素 rows 数组复用此流程，全过程通过代次号防止列表刷新后误提交。
 *
 * @param {Object} action 批量操作配置项（包含路径、方法、文案、校验与提示策略）
 * @param {Object[]} [rows] 待处理记录列表，默认使用当前工具栏已选中的记录
 * @param {Object} [extra] 额外合并到请求体的附加字段
 * @returns {Promise<void>} 批量请求流程执行结果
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
    // 1. 组装并校验待操作记录的 ID 集合，同时核对列表未在期间刷新
    const payload = prepareBatch(props.idKey, targets)
    if (originalGeneration !== generation) {
      throw new Error('列表已刷新，请重新选择记录。')
    }

    // 2. 拼接影响范围与警示文案并弹出二次确认框，确认后再次校验列表代次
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

    // 3. 发送单次批量请求，按普通批量与文件逐项结果分别提示，并清理选择通知刷新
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

// 对外暴露勾选同步、行可选判定、忙碌态与执行入口，供父级表格及行内操作复用
defineExpose({ select, selectable: canSelectRow, busy, execute })
</script>

<template>
  <div v-if="actions.length" class="batch-actions">
    <div class="batch-toolbar" role="group" aria-label="批量操作">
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
