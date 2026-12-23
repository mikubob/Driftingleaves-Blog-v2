<script setup>
/**
 * 菜单管理页面 - 提供后台系统菜单树的展示、配置与维护界面
 * 支持目录/页面/按钮三类节点的新建与编辑、权限绑定、同级手动排序、实时同步侧栏导航以及批量启用/禁用/叶子节点删除操作。
 */
import { nullable, useFormError } from '@/utils/form.js'
import { useDialogRequest, useLatestRequest } from '@/composables/useList.js'
import * as permissionApi from '@/api/permission.js'
import * as menuApi from '@/api/menu.js'
import * as authApi from '@/api/auth.js'
import { computed, onMounted, reactive, ref } from 'vue'
import { prepareBatch, syncRowStatus, batchStatus } from '@/utils/batch.js'
import { can, session } from '@/stores/session.js'
import { flattenMenus, pageRegistry } from '@/router/navigation.js'
import RequestError from '@/components/common/RequestError.vue'
import BatchActions from '@/components/table/BatchActions.vue'
import ManualOrder from '@/components/table/ManualOrder.vue'
import RowStatusActions from '@/components/table/RowStatusActions.vue'
import StatusTag from '@/components/common/StatusTag.vue'
import AdminBadge from '@/components/common/AdminBadge.vue'
import AdminIcon from '@/components/common/AdminIcon.vue'

// 表单错误提示、菜单树数据与权限下拉选项
const { formError, reportFormError } = useFormError()
const rows = ref([])
const permissions = ref([])
const { run, loading, error } = useLatestRequest()

// 编辑弹窗状态、提交/删除锁及可选内置图标集合
const saving = ref(false)
const deleting = ref(false)
const dialog = ref(false)
const id = ref('')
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

// 菜单表单数据模型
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

// 根据当前节点类型动态筛选合法的上级父节点（按钮归属页面，目录/页面归属目录）并排除自身
const parentOptions = computed(() =>
  flattenMenus(rows.value).filter(
    (node) =>
      node.menuId !== id.value &&
      (form.menuType === 'B' ? node.menuType === 'M' : node.menuType === 'D'),
  ),
)

/**
 * 加载完整菜单树及权限选项列表
 * 按权限并发拉取菜单树与权限字典，并校验返回结构为数组。
 *
 * @returns {Promise<void>} 加载请求 Promise
 */
function load() {
  return run(
    (signal) =>
      Promise.all([
        menuApi.getMenus(signal),
        can('sys:permission:query') ? permissionApi.getOptionsList(signal) : []
      ]),
    ([result, options]) => {
      if (!Array.isArray(result.data)) {
        throw new Error('菜单加载异常，请刷新页面后重试。')
      }
      rows.value = result.data
      permissions.value = options
    }
  )
}

// 详情加载控制器，防止快速切换编辑行时旧请求覆盖表单
const dialogRequest = useDialogRequest()

/**
 * 打开新建或编辑菜单弹窗
 * 新增时初始化默认页面类型表单；编辑时查询最新详情后回填各项路由与权限配置。
 *
 * @param {Object} [row] 待编辑的菜单节点，新建时不传
 * @returns {Promise<void>|undefined} 编辑模式返回详情加载 Promise，新建模式无返回值
 */
function edit(row) {
  formError.value = ''
  if (saving.value) {
    return
  }
  // 1. 新建菜单：取消可能未完成的详情请求并重置默认字段
  if (!row) {
    dialogRequest.cancel()
    id.value = ''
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
  // 2. 编辑菜单：拉取节点最新详情并回填表单及原始启用状态
  return dialogRequest.run(
    (signal) => menuApi.getDetail(row.menuId, signal),
    (result) => {
      id.value = row.menuId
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
    },
  )
}

/**
 * 切换菜单类型（目录/页面/按钮）时联动重置关联字段
 * 按钮类型清空路由和可见性，目录类型默认绑定 Layout 组件并清空权限关联。
 *
 * @returns {void}
 */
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

/**
 * 校验并提交保存菜单配置
 * 校验页面/按钮的权限及归属页面约束；编辑时若启用状态发生变化则单独调用状态更新接口。
 *
 * @returns {Promise<void>} 保存完成后的 Promise
 */
async function save() {
  // 1. 校验互斥状态以及页面/按钮的必填归属规则
  if (saving.value) {
    return
  }
  formError.value = ''
  if (form.menuType !== 'D' && !form.permissionId) {
    formError.value = '页面或按钮必须选择对应权限。'
    return
  }
  if (form.menuType === 'B' && !form.parentId) {
    formError.value = '按钮必须归属于一个页面。'
    return
  }
  saving.value = true
  try {
    // 2. 按节点类型组装菜单提交字段并保存基础资料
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
    await menuApi.save(id.value, body)
    // 3. 编辑模式下如启用状态发生变更，单独同步状态字段
    if (id.value && form.status !== initialStatus.value) {
      await syncRowStatus(menuApi.resource, id.value, 'batch-status', {
        status: form.status,
      })
      initialStatus.value = form.status
    }
    dialog.value = false
    ElMessage.success('菜单已保存')
    load()
  } catch (failure) {
    reportFormError(failure)
  } finally {
    saving.value = false
  }
}

/**
 * 二次确认后删除单个菜单节点
 * 删除前提醒需先处理子节点与角色授权关系。
 *
 * @param {Object} row 当前菜单节点记录
 * @returns {Promise<void>} 删除完成后的 Promise
 */
async function remove(row) {
  if (deleting.value || batch.value?.busy) {
    return
  }
  deleting.value = true
  try {
    // 1. 删除前确认节点名称并提示关联约束
    await ElMessageBox.confirm(
      `删除菜单「${row.menuName}」？请先移除子节点与相关角色授权。`,
      '删除菜单',
      { confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    deleting.value = false
    return
  }
  try {
    // 2. 确认后调用批量删除接口移除当前节点并刷新菜单树
    const payload = prepareBatch('menuId', [row])
    await menuApi.deleteBatch(payload)
    ElMessage.success('菜单已删除')
    load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    deleting.value = false
  }
}

onMounted(load)

// 批量操作、表格与手动排序弹窗组件引用
const batch = ref(null)
const batchTable = ref(null)
const manualOrder = ref(null)

/**
 * 打开指定菜单节点所在同级分组的手动排序弹窗
 *
 * @param {Object} row 当前菜单节点
 * @returns {void}
 */
function sortSiblings(row) {
  const parent = flattenMenus(rows.value).find((node) => node.menuId === row.parentId)
  manualOrder.value?.open(row.parentId, parent?.menuName)
}

// 刷新当前账号侧边栏菜单的请求控制器
const sidebarRequest = useLatestRequest((failure) => ElMessage.error(failure.message))

/**
 * 排序保存后同步刷新管理页菜单树与当前登录会话的侧栏菜单
 *
 * @returns {Promise<void[]>} 并发刷新请求 Promise
 */
function reloadSortedMenus() {
  return Promise.all([
    load(),
    sidebarRequest.run(
      (signal) => authApi.getMenus({ signal }),
      ({ data }) => {
        if (!Array.isArray(data)) {
          throw new Error('侧栏菜单加载异常，请刷新页面后重试。')
        }
        session.menus = data
      }
    )
  ])
}

// 按菜单修改与删除权限动态生成的批量操作配置
const batchActions = computed(() => {
  const actions = []
  if (can('sys:menu:update')) {
    actions.push(
      { label: '批量启用', type: 'success', ...batchStatus, body: { status: 1 } },
      { label: '批量禁用', type: 'warning', ...batchStatus, body: { status: 0 } },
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
            :resource="menuApi.resource"
            :disabled="loading || !!error || batch?.busy"
            @saved="reloadSortedMenus"
          />
          <el-button class="action-icon-button" aria-label="刷新菜单" @click="load"><AdminIcon name="refresh" /></el-button>
        </div>
      </div>
            <BatchActions
        ref="batch" :resource="menuApi.resource" id-key="menuId"
        :rows="rows" :table="batchTable" :actions="batchActions"
        :disabled="loading || !!error || deleting" @completed="load()"
      />
      <el-table
        ref="batchTable"
        @selection-change="batch?.select"
        v-if="!error"
        v-loading="loading || deleting || batch?.busy"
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
            <AdminBadge :tone="{ D: 'amber', M: 'blue', B: 'teal' }[row.menuType]">
              {{ { D: '目录', M: '页面', B: '按钮' }[row.menuType] ?? row.menuType }}
            </AdminBadge>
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
            <StatusTag :value="row.isVisible" />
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
      :close-on-press-escape="!saving"
    >
      <form class="edit-form" @submit.prevent="save">
        <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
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
              :disabled="saving || (Boolean(id) && !can('sys:menu:update'))"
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
