<script setup>
import { computed, onScopeDispose, ref } from 'vue'
import { isId, queryString, request } from '@/utils/request.js'
import ListPager from '@/components/common/ListPager.vue'
import RequestError from '@/components/common/RequestError.vue'

const props = defineProps({
  resource: { type: String, required: true },
  disabled: Boolean,
})
const emit = defineEmits(['saved'])
const visible = ref(false)
const loading = ref(false)
const saving = ref(false)
const error = ref('')
const scope = ref(null)
const scopeLabel = ref('')
const revision = ref('')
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
 * 打开排序列表，菜单只加载当前父菜单下的节点。
 * @param {string|null} [parentId] 父节点ID
 * @param {string} [parentName] 父节点名称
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

defineExpose({ open })

/** 每页条数变化后从第一页查看当前排序。 */
function changePageSize(size) {
  pageSize.value = size
  page.value = 1
}

/**
 * 加载同级记录的完整顺序及版本。
 * @returns {Promise<void>}
 */
async function load() {
  // 1. 切换排序范围时取消旧请求并重置选择。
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
  revision.value = ''
  try {
    const result = await request(endpoint.value, { signal: current.signal })
    // 2. 忽略被取消的结果，校验完整列表和版本。
    if (current.signal.aborted) {
      return
    }
    if (!result.revision || !Array.isArray(result.data)
      || !result.data.every((row) => isId(row?.id) && typeof row.label === 'string')) {
      throw new Error('排序列表加载异常，请重新加载。')
    }
    revision.value = result.revision
    // 3. 保存原始顺序供比较，后续移动会创建新数组。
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

onScopeDispose(() => controller?.abort())

/**
 * 更新跨页选择。
 * @param {Object[]} items 待处理记录
 * @param {boolean} checked 是否选中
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
 * 将选中项按原有顺序插入指定位置，并跳到新位置所在页。
 * @param {Set<string>} ids 移动的记录ID
 * @param {number} index 目标索引
 * @returns {void}
 */
function move(ids, index) {
  // 1. 先移出所选记录，保持它们之间的相对顺序。
  const moved = rows.value.filter((row) => ids.has(row.id))
  const remaining = rows.value.filter((row) => !ids.has(row.id))
  rows.value = [...remaining.slice(0, index), ...moved, ...remaining.slice(index)]
  // 2. 清空筛选并定位到新位置所在页。
  selected.value = new Set()
  search.value = ''
  page.value = Math.floor(index / pageSize.value) + 1
  movingToPosition.value = false
}

/**
 * 将选中项移到指定位置。
 * @param {string} destination 目标位置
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
 * 处理单行排序选择。
 * @param {Object} row 当前记录
 * @returns {void}
 */
function chooseRow(row) {
  selected.value = new Set([row.id])
  chooseMove('position')
}

/**
 * 记录被拖动的行。
 * @param {Event} event 触发事件
 * @param {Object} row 当前记录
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
 * 根据指针位置标记插入点。
 * @param {Event} event 触发事件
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
 * 清除拖动状态。
 * @returns {void}
 */
function endDrag() {
  dragging.value = ''
  dropTarget.value = null
}

/**
 * 按落点调整记录顺序。
 * @param {Event} event 触发事件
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
 * 标记拖动行和插入位置。
 * @param {Object} context 包含当前行的表格参数
 * @returns {string} 拖动提示类名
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
 * 保存当前范围的完整排序。
 * @returns {Promise<void>}
 */
async function save() {
  if (saving.value || loading.value || error.value || !dirty.value) {
    return
  }
  saving.value = true
  try {
    // 1. 携带加载时的版本提交完整顺序，避免覆盖并发调整。
    await request(endpoint.value, {
      method: 'PUT',
      revision: revision.value,
      body: { ids: rows.value.map((row) => row.id) },
    })
    // 2. 保存成功后关闭窗口并通知列表刷新。
    visible.value = false
    ElMessage.success('排序已保存')
    emit('saved')
  } catch (failure) {
    if (failure.status === 412) {
      error.value = '列表顺序已变化，请重新加载后排序。'
    } else {
      ElMessage.error(failure.message)
    }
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
