<script setup>
import { computed, onBeforeUnmount, onDeactivated, onMounted, reactive, ref } from 'vue'
import {
  ElButton,
  ElCard,
  ElDialog,
  ElInput,
  ElInputNumber,
  ElMessage,
  ElMessageBox,
  ElOption,
  ElRadio,
  ElRadioGroup,
  ElSelect,
  ElSwitch,
  ElTable,
  ElTableColumn,
  ElTag,
} from 'element-plus'
import 'element-plus/es/components/button/style/css'
import 'element-plus/es/components/card/style/css'
import 'element-plus/es/components/dialog/style/css'
import 'element-plus/es/components/input/style/css'
import 'element-plus/es/components/input-number/style/css'
import 'element-plus/es/components/message/style/css'
import 'element-plus/es/components/message-box/style/css'
import 'element-plus/es/components/option/style/css'
import 'element-plus/es/components/radio/style/css'
import 'element-plus/es/components/radio-group/style/css'
import 'element-plus/es/components/select/style/css'
import 'element-plus/es/components/switch/style/css'
import 'element-plus/es/components/table/style/css'
import 'element-plus/es/components/table-column/style/css'
import 'element-plus/es/components/tag/style/css'
import { getOptions, request } from '../api.js'
import { prepareBatch, syncRowStatus } from '../batch.js'
import { can, session } from '../session.js'
import { flattenMenus, pageRegistry } from '../navigation.js'
import { nullable } from '../form.js'
import RequestError from '../components/RequestError.vue'
import BatchActions from '../components/BatchActions.vue'
import ManualOrder from '../components/ManualOrder.vue'
import RowStatusActions from '../components/RowStatusActions.vue'
import StatusTag from '../components/StatusTag.vue'
import AdminIcon from '../components/AdminIcon.vue'

const rows = ref([])
const permissions = ref([])
const loading = ref(false)
const saving = ref(false)
const error = ref('')
const dialog = ref(false)
const id = ref('')
const revision = ref('')
const initialStatus = ref(1)
const icons = [
  'document',
  'folder',
  'tag',
  'chat',
  'link',
  'picture',
  'music',
  'mail',
  'user',
  'lock',
  'menu',
  'key',
  'setting',
  'home',
  'chart',
]
const form = reactive({
  parentId: null,
  menuCode: '',
  menuName: '',
  menuType: 'M',
  routeName: '',
  path: '',
  component: '',
  icon: '',
  permissionId: null,
  sortOrder: 0,
  isVisible: 1,
  keepAlive: 0,
  status: 1,
})
const parentOptions = computed(() =>
  flattenMenus(rows.value).filter(
    (node) =>
      node.menuId !== id.value &&
      (form.menuType === 'B' ? node.menuType === 'M' : node.menuType === 'D'),
  ),
)

async function load() {
  loading.value = true
  error.value = ''
  try {
    const result = await request('/admin/menus')
    if (!Array.isArray(result.data)) {
      throw new Error('菜单加载异常，请刷新页面后重试；仍失败时请联系管理员。')
    }
    rows.value = result.data
    if (can('sys:permission:query')) {
      permissions.value = await getOptions('/admin/permissions')
    }
  } catch (failure) {
    error.value = failure.message
  } finally {
    loading.value = false
  }
}

let editController

/** 取消未完成的菜单详情拉取请求，防止快速切换记录时旧响应覆盖表单。 */
function cancelEditLoad() {
  editController?.abort()
  editController = undefined
}

onBeforeUnmount(cancelEditLoad)
onDeactivated(cancelEditLoad)

async function edit(row) {
  cancelEditLoad()
  if (!row) {
    id.value = ''
    revision.value = ''
    initialStatus.value = 1
    Object.assign(form, {
      parentId: null,
      menuCode: '',
      menuName: '',
      menuType: 'M',
      routeName: '',
      path: '',
      component: '',
      icon: '',
      permissionId: null,
      sortOrder: 0,
      isVisible: 1,
      keepAlive: 0,
      status: 1,
    })
    dialog.value = true
    return
  }
  const controller = new AbortController()
  editController = controller
  try {
    const result = await request(`/admin/menus/${row.menuId}`, { signal: controller.signal })
    if (controller.signal.aborted) {
      return
    }
    id.value = row.menuId
    revision.value = result.revision
    const data = result.data
    initialStatus.value = data.status
    Object.assign(form, {
      parentId: data.parentId,
      menuCode: data.menuCode,
      menuName: data.menuName,
      menuType: data.menuType,
      routeName: data.routeName || '',
      path: data.path || '',
      component: data.component || '',
      icon: data.icon || '',
      permissionId: data.permissionId,
      sortOrder: data.sortOrder,
      isVisible: data.isVisible,
      keepAlive: data.keepAlive,
      status: data.status,
    })
    dialog.value = true
  } catch (failure) {
    if (failure?.name === 'AbortError' || controller.signal.aborted) {
      return
    }
    ElMessage.error(failure.message)
  }
}

function changeType() {
  form.parentId = null
  form.keepAlive = 0
  if (form.menuType === 'B') {
    form.isVisible = 0
    form.routeName = ''
    form.path = ''
    form.component = ''
  } else {
    form.isVisible = 1
    form.component = form.menuType === 'D' ? 'Layout' : ''
  }
  if (form.menuType === 'D') {
    form.permissionId = null
  }
}

async function save() {
  if (form.menuType !== 'D' && !form.permissionId) {
    ElMessage.error('页面或按钮必须选择对应权限。')
    return
  }
  if (form.menuType === 'B' && !form.parentId) {
    ElMessage.error('按钮必须归属于一个页面。')
    return
  }
  saving.value = true
  try {
    const body = {
      parentId: form.parentId,
      menuName: form.menuName,
      menuType: form.menuType,
      routeName: form.menuType === 'B' ? null : form.routeName,
      path: form.menuType === 'B' ? null : form.path,
      component: form.menuType === 'B' ? null : form.component,
      icon: nullable(form.icon),
      permissionId: form.menuType === 'D' ? null : form.permissionId,
      sortOrder: form.sortOrder,
      isVisible: form.menuType === 'B' ? 0 : form.isVisible,
      keepAlive: form.menuType === 'M' ? form.keepAlive : 0,
    }
    if (!id.value) {
      body.status = form.status
      body.menuCode = form.menuCode
    }
    const saved = await request(id.value ? `/admin/menus/${id.value}` : '/admin/menus', {
      method: id.value ? 'PUT' : 'POST',
      revision: id.value ? revision.value : undefined,
      body,
    })
    if (saved?.revision) {
      revision.value = saved.revision
    }
    if (id.value && form.status !== initialStatus.value) {
      await syncRowStatus('/admin/menus', 'menuId', id.value, saved?.revision, 'batch-status', {
        status: form.status,
      })
      initialStatus.value = form.status
    }
    dialog.value = false
    ElMessage.success('菜单已保存')
    load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    saving.value = false
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(
      `删除菜单「${row.menuName}」？请先移除子节点与相关角色授权。`,
      '删除菜单',
      { confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    const payload = await prepareBatch('/admin/menus', 'menuId', [row])
    await request('/admin/menus/batch-delete', { method: 'POST', body: payload })
    ElMessage.success('菜单已删除')
    load()
  } catch (failure) {
    ElMessage.error(failure.message)
  }
}
onMounted(load)

const batch = ref(null)
const batchTable = ref(null)
const manualOrder = ref(null)

function sortSiblings(row) {
  const parent = flattenMenus(rows.value).find((node) => node.menuId === row.parentId)
  manualOrder.value?.open(row.parentId, parent?.menuName)
}

/** 保存后同步后台菜单树和当前账号的侧栏顺序。 */
async function reloadSortedMenus() {
  await Promise.all([
    load(),
    request('/admin/me/menus').then(({ data }) => {
      if (Array.isArray(data)) {
        session.menus = data
      }
    }).catch((failure) => ElMessage.error(failure.message)),
  ])
}
const batchActions = computed(() => {
  const actions = []
  if (can('sys:menu:update')) {
    actions.push(
      { label: '批量启用', type: 'success', path: 'batch-status', method: 'PUT', body: { status: 1 } },
      { label: '批量禁用', type: 'warning', path: 'batch-status', method: 'PUT', body: { status: 0 } },
    )
  }
  if (can('sys:menu:delete')) {
    actions.push({
      label: '批量删除',
      accept: (row) => !row.children?.length,
      invalidMessage: '只能删除叶子菜单，请移除仍有子节点的选择。',
      path: 'batch-delete',
      danger: true,
      warning: '仅可删除叶子节点，同时清理角色菜单关联，不删除接口权限。',
    })
  }
  return actions
})
</script>

<template>
  <section>
    <div class="page-header">
      <div>
        <h1>菜单管理</h1>
        <p class="muted-text">隐藏菜单不会撤销接口权限。</p>
      </div>
      <el-button v-if="can('sys:menu:create')" type="primary" @click="edit()">
        <AdminIcon name="plus" />
        新建菜单
      </el-button>
    </div>
    <RequestError :message="error" @retry="load" />
    <el-card shadow="never">
      <div class="card-heading">
        <h2>完整菜单树</h2>
        <div class="heading-actions">
          <ManualOrder
            v-if="can('sys:menu:update')"
            ref="manualOrder"
            resource="/admin/menus"
            :disabled="loading || !!error || batch?.busy"
            @saved="reloadSortedMenus"
          />
          <el-button class="action-icon-button" aria-label="刷新菜单" @click="load"><AdminIcon name="refresh" /></el-button>
        </div>
      </div>
            <BatchActions
        ref="batch" resource="/admin/menus" id-key="menuId"
        :rows="rows" :table="batchTable" :actions="batchActions"
        :disabled="loading || !!error" @completed="load()"
      />
      <el-table
        ref="batchTable"
        @selection-change="batch?.select"
        v-if="!error"
        v-loading="loading || batch?.busy"
        :data="rows"
        row-key="menuId"
        border
        stripe
        :tree-props="{ children: 'children' }"
        empty-text="暂无菜单"
      >
        <el-table-column v-if="batchActions.length" type="selection" width="48" fixed="left" :selectable="batch?.selectable" />
        <el-table-column prop="menuName" label="菜单名称" min-width="230" />
        <el-table-column label="类型" width="80">
          <template #default="{ row }">
            <el-tag
              :type="{ D: 'warning', M: 'primary', B: 'success' }[row.menuType]"
              :class="{ 'tag-page': row.menuType === 'M' }"
              size="small"
            >
              {{ { D: '目录', M: '页面', B: '按钮' }[row.menuType] }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="路由路径" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">{{ row.path || '—' }}</template>
        </el-table-column>
        <el-table-column label="组件键" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">{{ row.component || '—' }}</template>
        </el-table-column>
        <el-table-column prop="sortOrder" label="排序" width="80" align="right">
          <template #default="{ row }">
            <el-button
              v-if="can('sys:menu:update')"
              link
              :disabled="loading || batch?.busy"
              :aria-label="'调整 ' + row.menuName + ' 的同级顺序'"
              @click="sortSiblings(row)"
            >{{ row.sortOrder }}</el-button>
            <span v-else>{{ row.sortOrder }}</span>
          </template>
        </el-table-column>
        <el-table-column label="显示" width="80">
          <template #default="{ row }">
            <el-tag :type="row.isVisible ? 'success' : 'info'" size="small">
              {{ row.isVisible ? '显示' : '隐藏' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }"><StatusTag :value="row.status" kind="enabled" /></template>
        </el-table-column>
        <el-table-column label="操作" align="right" width="240">
          <template #default="{ row }">
            <RowStatusActions :row="row" :actions="batchActions" :batch="batch" :disabled="loading" />
            <el-button type="primary" v-if="can('sys:menu:update')" link @click="edit(row)">编辑</el-button>
            <el-button type="danger" v-if="can('sys:menu:delete')" link @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
    <el-dialog
      v-model="dialog"
      :title="id ? '编辑菜单' : '新建菜单'"
      width="680px"
      :close-on-click-modal="false"
      :show-close="!saving"
    >
      <form class="edit-form" @submit.prevent="save">
        <div class="form-row">
          <label>
            菜单编码
            <el-input
              v-model="form.menuCode"
              :disabled="Boolean(id)"
              required
              maxlength="64"
              pattern="[A-Za-z0-9:_-]+"
            />
          </label>
          <label>
            菜单名称
            <el-input v-model="form.menuName" required maxlength="64" />
          </label>
        </div>
        <label>
          菜单类型
          <el-radio-group v-model="form.menuType" @change="changeType">
            <el-radio value="D">目录</el-radio>
            <el-radio value="M">页面</el-radio>
            <el-radio value="B">按钮</el-radio>
          </el-radio-group>
        </label>
        <label>
          上级节点
          <el-select
            v-model="form.parentId"
            clearable
            filterable
            placeholder="根节点"
            @clear="form.parentId = null"
          >
            <el-option
              v-for="parent in parentOptions"
              :key="parent.menuId"
              :value="parent.menuId"
              :label="parent.menuName"
            />
          </el-select>
        </label>
        <template v-if="form.menuType !== 'B'">
          <div class="form-row">
            <label>
              路由名称
              <el-input
                v-model="form.routeName"
                required
                maxlength="64"
                pattern="[A-Za-z][A-Za-z0-9_]*"
              />
            </label>
            <label>
              路由路径
              <el-input
                v-model="form.path"
                required
                maxlength="255"
                pattern="/(?!/)[A-Za-z0-9/_-]*"
              />
            </label>
          </div>
          <label>
            本地组件键
            <el-select v-model="form.component" filterable>
              <el-option v-if="form.menuType === 'D'" value="Layout" label="目录布局 · Layout" />
              <el-option
                v-for="(entry, componentKey) in pageRegistry"
                v-else
                :key="componentKey"
                :value="componentKey"
                :label="`${entry.title} · ${componentKey}`"
              />
            </el-select>
          </label>
        </template>
        <label v-if="form.menuType !== 'D' && can('sys:permission:query')">
          对应权限
          <el-select v-model="form.permissionId" filterable>
            <el-option
              v-for="permission in permissions"
              :key="permission.permissionId"
              :value="permission.permissionId"
              :label="`${permission.permissionName} · ${permission.permissionCode}`"
            />
          </el-select>
        </label>
        <label v-else-if="form.menuType !== 'D'">
          权限 ID
          <el-input v-model="form.permissionId" required pattern="[1-9][0-9]{0,18}" />
        </label>
        <div class="form-row">
          <label>
            图标
            <el-select v-model="form.icon" clearable>
              <el-option v-for="icon in icons" :key="icon" :value="icon" :label="icon" />
            </el-select>
          </label>
          <label>
            排序
            <el-input-number
              v-model="form.sortOrder"
              :min="-2147483648"
              :max="2147483647"
              :precision="0"
            />
          </label>
        </div>
        <div class="form-row">
          <label v-if="form.menuType !== 'B'">
            显示菜单
            <el-switch v-model="form.isVisible" :active-value="1" :inactive-value="0" />
          </label>
          <label v-if="form.menuType === 'M'">
            缓存页面
            <el-switch v-model="form.keepAlive" :active-value="1" :inactive-value="0" />
          </label>
          <label>
            启用菜单
            <el-switch
              v-model="form.status"
              :active-value="1"
              :inactive-value="0"
              :disabled="Boolean(id) && !can('sys:menu:update')"
            />
          </label>
        </div>
        <div class="dialog-actions">
          <el-button :disabled="saving" @click="dialog = false">取消</el-button>
          <el-button type="primary" native-type="submit" :loading="saving">保存菜单</el-button>
        </div>
      </form>
    </el-dialog>
  </section>
</template>

<style scoped>
/* 主题把 --el-color-primary 改成了黑色，type="primary" 的「页面」标签会渲染成灰白；这里单独给回蓝色 */
.el-tag.el-tag--primary.tag-page {
  --el-tag-bg-color: var(--admin-accent-bg);
  --el-tag-border-color: var(--admin-border);
  --el-tag-text-color: #2b6cb0;
}

html.dark .el-tag.el-tag--primary.tag-page {
  --el-tag-bg-color: var(--admin-blue-badge-bg);
  --el-tag-border-color: transparent;
  --el-tag-text-color: var(--admin-blue-badge-text);
}
</style>
