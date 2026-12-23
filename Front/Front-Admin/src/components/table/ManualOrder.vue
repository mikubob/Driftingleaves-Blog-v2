<script setup>
/**
 * 手动排序弹窗组件 - 提供同级资源的全量排序加载、跨页勾选移动、拖拽调序与整体保存能力
 * 支持按父节点范围（如菜单同级节点）拉取排序列表，内置关键词筛选、移至开头/末尾/指定名次及单行拖拽交互，保存后触发 saved 事件刷新列表。
 */
import { computed, onScopeDispose, ref } from 'vue'
import { isId, queryString, request } from '@/utils/request.js'
import ListPager from '@/components/common/ListPager.vue'
import RequestError from '@/components/common/RequestError.vue'

// 组件入参：resource 为排序接口对应的资源前缀，disabled 控制触发按钮是否禁用
const props = defineProps({
  resource: { type: String, required: true },
  disabled: Boolean,
})

// 对外事件：saved 在排序成功提交后端后通知父列表重新查询
const emit = defineEmits(['saved'])

// 弹窗与异步请求状态（显隐、加载/保存态、错误信息及当前排序范围）
const visible = ref(false)
const loading = ref(false)
const saving = ref(false)
const error = ref('')
const scope = ref(null)
const scopeLabel = ref('')

// 排序列表数据、跨页勾选集、前端搜索分页以及位置移动/拖拽交互状态
const original = ref([])
const rows = ref([])
const selected = ref(new Set())
const search = ref('')
const page = ref(1)
const pageSize = ref(10)
const position = ref(null)
const movingToPosition = ref(false)
const menuOpen = ref(false)
const dragging = ref('')
const dropTarget = ref(null)
let controller

// 派生视图数据：搜索过滤、当前页切片、总页数、ID 到名次索引、脏变更检测与接口地址
const keyword = computed(() => search.value.trim().toLocaleLowerCase())
const matches = computed(() => rows.value.filter((row) => row.label.toLocaleLowerCase().includes(keyword.value)))
const start = computed(() => (page.value - 1) * pageSize.value)
const pageRows = computed(() => matches.value.slice(start.value, start.value + pageSize.value))
const pageCount = computed(() => Math.max(1, Math.ceil(matches.value.length / pageSize.value)))
const ranks = computed(() => new Map(rows.value.map((row, index) => [row.id, index])))
const dirty = computed(() => rows.value.some((row, index) => row.id !== original.value[index]?.id))
const pageSelectedCount = computed(() => pageRows.value.filter((row) => selected.value.has(row.id)).length)
const lastPosition = computed(() => rows.value.length - selected.value.size + 1)
const endpoint = computed(() => `${props.resource}/sort-order${queryString({ parentId: scope.value })}`)

/**
 * 打开手动排序弹窗并加载目标范围的完整顺序
 * 普通列表直接不传参打开全量排序；树形菜单等分层资源可传入父节点 ID 与名称仅排序同级节点。
 *
 * @param {string | null} [parentId] 父节点 ID，为空表示顶层或平铺列表
 * @param {string} [parentName] 父节点名称，用于拼接弹窗标题
 * @returns {void}
 */
function open(parentId = null, parentName = '') {
  if (saving.value) {
    return
  }
  scope.value = parentId
  scopeLabel.value = parentName
  visible.value = true
  load()
}

// 对外暴露 open 方法，便于树形表格行内入口按指定父节点唤起排序弹窗
defineExpose({ open })

/**
 * 切换每页显示条数并回到第一页查看当前排序
 *
 * @param {number} size 新的每页条数
 * @returns {void}
 */
function changePageSize(size) {
  pageSize.value = size
  page.value = 1
}

/**
 * 拉取当前排序范围内的完整记录列表
 * 切换范围或重试时中止前序请求，校验返回数组格式合法后分别记录原始顺序与可编辑顺序。
 *
 * @returns {Promise<void>} 加载请求执行结果
 */
async function load() {
  // 1. 中止前一次未完成请求并重置搜索、分页、勾选及列表数据
  controller?.abort()
  const current = new AbortController()
  controller = current
  loading.value = true
  error.value = ''
  search.value = ''
  page.value = 1
  selected.value = new Set()
  movingToPosition.value = false
  rows.value = []
  original.value = []
  try {
    const result = await request(endpoint.value, { signal: current.signal })
    // 2. 忽略已被取消的过期响应，并校验每条排序记录包含合法 id 与 label
    if (current.signal.aborted) {
      return
    }
    if (!Array.isArray(result.data)
      || !result.data.every((row) => isId(row?.id) && typeof row.label === 'string')) {
      throw new Error('排序列表加载异常，请重新加载。')
    }
    // 3. 保存原始快照供脏状态对比，后续调序均基于新数组替换 rows
    original.value = result.data
    rows.value = result.data
  } catch (failure) {
    if (!current.signal.aborted) {
      error.value = failure.message
    }
  } finally {
    if (controller === current) {
      loading.value = false
    }
  }
}

// 作用域销毁时取消未完成的排序列表请求
onScopeDispose(() => controller?.abort())

/**
 * 批量更新跨页勾选集合
 * 勾选变更时收起“移到指定名次”输入条，避免已输入的最大名次上限失效。
 *
 * @param {Object[]} items 待勾选或取消勾选的记录数组
 * @param {boolean} checked 目标勾选状态
 * @returns {void}
 */
function selectRows(items, checked) {
  const next = new Set(selected.value)
  for (const row of items) {
    if (checked) {
      next.add(row.id)
    } else {
      next.delete(row.id)
    }
  }
  selected.value = next
  movingToPosition.value = false
}

/**
 * 将指定记录集合按原有相对顺序插入目标索引，并自动跳转到目标位置所在页
 *
 * @param {Set<string>} ids 待移动记录的 ID 集合
 * @param {number} index 插入到剩余数组中的 0 基目标索引
 * @returns {void}
 */
function move(ids, index) {
  // 1. 分离待移动项与剩余项（保持相对顺序），并在目标索引处重新拼接
  const moved = rows.value.filter((row) => ids.has(row.id))
  const remaining = rows.value.filter((row) => !ids.has(row.id))
  rows.value = [...remaining.slice(0, index), ...moved, ...remaining.slice(index)]
  // 2. 移动后清空勾选与搜索词，并切换页码以便用户立即确认落位结果
  selected.value = new Set()
  search.value = ''
  page.value = Math.floor(index / pageSize.value) + 1
  movingToPosition.value = false
}

/**
 * 处理下拉菜单中的快捷移动指令（开头、末尾或展开指定名次表单）
 *
 * @param {'first' | 'last' | 'position'} destination 目标移动方式
 * @returns {void}
 */
function chooseMove(destination) {
  if (destination === 'position') {
    position.value = null
    movingToPosition.value = true
    return
  }
  move(selected.value, destination === 'first' ? 0 : lastPosition.value - 1)
}

/**
 * 点击单行抓手按钮时快速选中该行并展开指定名次输入框
 *
 * @param {Object} row 当前点击的排序记录
 * @returns {void}
 */
function chooseRow(row) {
  selected.value = new Set([row.id])
  chooseMove('position')
}

/**
 * 开始拖拽单行记录，筛选中或保存中时阻止拖拽
 *
 * @param {DragEvent} event 原生拖拽开始事件
 * @param {Object} row 被拖动的记录
 * @returns {void}
 */
function startDrag(event, row) {
  if (keyword.value || saving.value) {
    event.preventDefault()
    return
  }
  dragging.value = row.id
  event.dataTransfer.effectAllowed = 'move'
  event.dataTransfer.setData('text/plain', row.id)
}

/**
 * 拖拽经过表格行时，根据鼠标纵坐标相对于行中线的位置计算前置/后置插入线
 *
 * @param {DragEvent} event 原生拖拽经过事件
 * @returns {void}
 */
function dragOver(event) {
  const element = event.target.closest('tr')
  const id = element?.querySelector('.sort-rank')?.dataset.id
  if (!dragging.value || !id || id === dragging.value) {
    dropTarget.value = null
    return
  }
  event.preventDefault()
  const bounds = element.getBoundingClientRect()
  dropTarget.value = { id, after: event.clientY >= bounds.top + bounds.height / 2 }
}

/**
 * 清理当前拖拽状态与高亮落点标记
 *
 * @returns {void}
 */
function endDrag() {
  dragging.value = ''
  dropTarget.value = null
}

/**
 * 在拖拽释放时依据落点行及上下半区换算最终索引并执行移动
 *
 * @param {DragEvent} event 原生拖拽释放事件
 * @returns {void}
 */
function drop(event) {
  const id = event.target.closest('tr')?.querySelector('.sort-rank')?.dataset.id
  if (!dragging.value || !id || dropTarget.value?.id !== id) {
    return
  }
  event.preventDefault()
  const index = ranks.value.get(id) + Number(dropTarget.value.after)
    - Number(ranks.value.get(dragging.value) < ranks.value.get(id))
  move(new Set([dragging.value]), index)
  endDrag()
}

/**
 * 计算表格行的拖拽状态类名（拖动中半透明、落点行顶部或底部指示线）
 *
 * @param {{ row: Object }} context Element Plus 表格行上下文对象
 * @returns {string} 行样式类名
 */
function rowClass({ row }) {
  if (row.id === dragging.value) {
    return 'sort-row-dragging'
  }
  if (row.id === dropTarget.value?.id) {
    return dropTarget.value.after ? 'sort-drop-after' : 'sort-drop-before'
  }
  return ''
}

/**
 * 向后端提交当前范围的完整排序结果
 * 仅在加载成功且顺序确有变动（dirty）时发送 PUT 请求，保存后关闭弹窗并通知父页面刷新。
 *
 * @returns {Promise<void>} 保存请求执行结果
 */
async function save() {
  if (saving.value || loading.value || error.value || !dirty.value) {
    return
  }
  saving.value = true
  try {
    // 1. 按当前列表顺序提取完整 ID 配列提交保存
    await request(endpoint.value, {
      method: 'PUT',
      body: { ids: rows.value.map((row) => row.id) },
    })
    // 2. 保存成功后关闭弹窗、提示用户并通知父列表刷新
    visible.value = false
    ElMessage.success('排序已保存')
    emit('saved')
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-button :disabled="disabled" @click="open()">调整排序</el-button>
  <el-dialog
    v-model="visible"
    :title="scopeLabel ? '调整排序 · ' + scopeLabel : '调整排序'"
    width="min(720px, calc(100vw - 28px))"
    top="6vh"
    :close-on-click-modal="false"
    :close-on-press-escape="!saving"
    :show-close="!saving"
    @close="controller?.abort()"
  >
    <RequestError :message="error" @retry="load" />
    <div v-if="!error" v-loading="loading || saving">
      <div class="sort-toolbar">
        <el-input
          v-model="search"
          clearable
          maxlength="100"
          aria-label="搜索排序记录"
          placeholder="搜索名称"
          @input="page = 1"
        />
        <span aria-live="polite">已选 {{ selected.size }} 条</span>
        <el-dropdown
          trigger="click"
          placement="bottom-start"
          popper-class="manual-order-popper"
          :disabled="!selected.size || saving"
          @visible-change="menuOpen = $event"
          @command="chooseMove"
        >
          <el-button :disabled="!selected.size || saving">
            移动位置
            <span aria-hidden="true" class="sort-chevron" :class="{ 'is-open': menuOpen }" />
          </el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="first">移到开头</el-dropdown-item>
              <el-dropdown-item command="last">移到末尾</el-dropdown-item>
              <el-dropdown-item command="position">移到指定名次</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div>
      <Transition name="sort-position">
        <form
          v-if="movingToPosition"
          class="sort-position"
          @submit.prevent="position >= 1 && position <= lastPosition && move(selected, position - 1)"
        >
          <label for="manual-order-position">从第几名开始（1–{{ lastPosition }}）</label>
          <el-input-number
            id="manual-order-position"
            v-model="position"
            :min="1"
            :max="lastPosition"
            :precision="0"
            :controls="false"
          />
          <el-button @click="movingToPosition = false">取消</el-button>
          <el-button type="primary" native-type="submit" :disabled="!position">移动</el-button>
        </form>
      </Transition>
      <el-table
        :data="pageRows"
        row-key="id"
        stripe
        border
        max-height="48vh"
        empty-text="暂无记录"
        :row-class-name="rowClass"
        @dragover="dragOver"
        @drop="drop"
      >
        <el-table-column width="48">
          <template #header>
            <el-checkbox
              aria-label="勾选本页全部记录"
              :model-value="!!pageRows.length && pageSelectedCount === pageRows.length"
              :indeterminate="pageSelectedCount > 0 && pageSelectedCount < pageRows.length"
              :disabled="!pageRows.length"
              @change="selectRows(pageRows, $event)"
            />
          </template>
          <template #default="{ row }">
            <el-checkbox
              :aria-label="'选择 ' + row.label"
              :model-value="selected.has(row.id)"
              @change="selectRows([row], $event)"
            />
          </template>
        </el-table-column>
        <el-table-column prop="label" label="名称" min-width="160" show-overflow-tooltip />
        <el-table-column label="名次" width="115">
          <template #default="{ row }">
            <div class="sort-rank" :data-id="row.id">
              <button
                type="button"
                class="sort-grip"
                :class="{ 'is-filtered': keyword }"
                :draggable="!keyword"
                :aria-label="'移动 ' + row.label"
                :title="keyword ? '点击输入名次' : '拖拽调整顺序，或点击输入名次'"
                @click="chooseRow(row)"
                @dragstart="startDrag($event, row)"
                @dragend="endDrag"
              />
              {{ ranks.get(row.id) + 1 }}
            </div>
          </template>
        </el-table-column>
      </el-table>
      <ListPager
        :page="page"
        :page-size="pageSize"
        :total="String(matches.length)"
        :total-pages="String(pageCount)"
        :loading="loading || saving"
        @change="page = $event"
        @size-change="changePageSize"
      />
    </div>
    <template #footer>
      <el-button :disabled="saving" @click="visible = false">取消排序</el-button>
      <el-button type="primary" :disabled="!dirty || !!error" :loading="saving" @click="save">保存排序</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.sort-toolbar,
.sort-position {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 14px;
}
.sort-toolbar > .el-input {
  width: min(215px, 100%);
  margin-right: auto;
}
.sort-position {
  padding: 10px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 6px;
  background: var(--el-fill-color-lighter);
}
.sort-position .el-input-number { width: 88px; }
.sort-chevron {
  width: 6px;
  height: 6px;
  border-right: 1px solid currentColor;
  border-bottom: 1px solid currentColor;
  transform: translateY(-2px) rotate(45deg);
  transition: transform .2s ease;
}
.sort-chevron.is-open { transform: translateY(2px) rotate(225deg); }
.sort-position-enter-active,
.sort-position-leave-active { transition: opacity .18s ease, transform .18s ease; }
.sort-position-enter-from,
.sort-position-leave-to { opacity: 0; transform: translateY(-5px); }
.sort-rank {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 4px 0;
}
.sort-grip {
  display: grid;
  place-items: center;
  width: 24px;
  height: 24px;
  padding: 0;
  border: 0;
  border-radius: 5px;
  background: transparent;
  color: var(--el-text-color-secondary);
  cursor: grab;
}
.sort-grip.is-filtered { cursor: pointer; }
.sort-grip:hover { background: var(--el-fill-color); color: var(--el-text-color-primary); }
.sort-grip::before {
  content: '';
  width: 10px;
  height: 14px;
  background: radial-gradient(circle, currentColor 1px, transparent 1.4px) 1px 1px / 4px 4px;
}
:deep(.sort-row-dragging) { opacity: .45; }
:deep(.sort-drop-before > td) { box-shadow: inset 0 2px var(--el-color-primary); }
:deep(.sort-drop-after > td) { box-shadow: inset 0 -2px var(--el-color-primary); }
:global(.manual-order-popper .el-dropdown-menu) {
  animation: manual-order-menu-enter .2s cubic-bezier(.22, 1, .36, 1);
}
@keyframes manual-order-menu-enter {
  from { opacity: 0; transform: translateY(-5px) scale(.97); }
  to { opacity: 1; transform: translateY(0) scale(1); }
}
</style>
