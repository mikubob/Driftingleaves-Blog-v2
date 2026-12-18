<script setup>
import { useFormError } from '@/composables/useFormError.js'
import * as permissionApi from '@/api/permission.js'
import * as roleApi from '@/api/role.js'
import * as menuApi from '@/api/menu.js'
import RowMoreActions from '@/components/table/RowMoreActions.vue'
import { onBeforeUnmount, onDeactivated, onMounted, reactive, ref, computed } from 'vue'
import { prepareBatch, syncRowStatus, batchStatus } from '@/utils/batch.js'
import { can } from '@/stores/session.js'
import { flattenMenus } from '@/router/navigation.js'
import { nullable } from '@/utils/form.js'
import { useList } from '@/composables/useList.js'
import ListPager from '@/components/common/ListPager.vue'
import RequestError from '@/components/common/RequestError.vue'
import BatchActions from '@/components/table/BatchActions.vue'
import RowStatusActions from '@/components/table/RowStatusActions.vue'
import StatusTag from '@/components/common/StatusTag.vue'
import AdminBadge from '@/components/common/AdminBadge.vue'
import AdminIcon from '@/components/common/AdminIcon.vue'

const { formError, reportFormError } = useFormError()

const {
  filters, rows, page, pageSize, total, totalPages, loading, error, load, reset, changePage, changePageSize,
} = useList(
  roleApi.resource,
  { keyword: '', status: '' },
)
const dialog = ref(false)
const grantsDialog = ref(false)
const saving = ref(false)
const deleting = ref(false)
const id = ref('')
const revision = ref('')
const initialStatus = ref(1)
const permissions = ref([])
const menus = ref([])
const permissionIds = ref([])
const menuIds = ref([])
const form = reactive({ roleCode: '', roleName: '', description: '', dataScope: 'SELF', status: 1 })

let editController

/**
 * 取消未完成的角色详情或授权拉取请求，防止快速切换记录时旧响应覆盖表单。
 * @returns {void}
 */
function cancelEditLoad() {
  editController?.abort()
  editController = undefined
}

onBeforeUnmount(cancelEditLoad)
onDeactivated(cancelEditLoad)

/**
 * 打开新增或编辑表单。
 * @param {Object} row 当前记录，新增时省略
 * @returns {Promise<void>}
 */
async function edit(row) {
  formError.value = ''
  if (saving.value) {
    return
  }
  // 1. 取消上次加载，新增时直接初始化表单。
  cancelEditLoad()
  if (!row) {
    id.value = ''
    revision.value = ''
    initialStatus.value = 1
    Object.assign(form, {
      roleCode: '',
      roleName: '',
      description: '',
      dataScope: 'SELF',
      status: 1,
    })
    dialog.value = true
    return
  }
  // 2. 编辑时只回填当前请求的详情和版本，忽略已取消的响应。
  const controller = new AbortController()
  editController = controller
  try {
    const result = await roleApi.getDetail(row.roleId, controller.signal)
    if (controller.signal.aborted) {
      return
    }
    id.value = row.roleId
    revision.value = result.revision
    const data = result.data
    initialStatus.value = data.status
    Object.assign(form, {
      roleCode: data.roleCode,
      roleName: data.roleName,
      description: data.description || '',
      dataScope: data.dataScope,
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

/**
 * 保存角色。
 * @returns {Promise<void>}
 */
async function save() {
  if (saving.value) {
    return
  }
  formError.value = ''
  saving.value = true
  try {
    const body = {
      roleName: form.roleName,
      description: nullable(form.description),
      dataScope: form.dataScope,
    }
    if (!id.value) {
      body.status = form.status
      body.roleCode = form.roleCode
    }
    // 1. 先保存资料，编辑时用详情版本检查并发修改。
    const saved = await roleApi.save(id.value, body, revision.value)
    revision.value = saved.revision
    if (id.value && form.status !== initialStatus.value) {
      // 2. 状态有变化才单独更新，仅使用本次保存返回的版本。
      await syncRowStatus(roleApi.resource, id.value, saved.revision, 'batch-status', {
        status: form.status,
      })
      initialStatus.value = form.status
    }
    dialog.value = false
    ElMessage.success('角色已保存')
    load()
  } catch (failure) {
    reportFormError(failure)
  } finally {
    saving.value = false
  }
}

/**
 * 打开角色授权表单。
 * @param {Object} row 当前记录
 * @returns {Promise<void>}
 */
async function grant(row) {
  formError.value = ''
  if (saving.value) {
    return
  }
  cancelEditLoad()
  const controller = new AbortController()
  editController = controller
  try {
    // 1. 同时读取当前授权和候选项，保留已分配的标识。
    const [current, dictionary, menuResult] = await Promise.all([
      roleApi.getDetail(row.roleId, controller.signal),
      permissionApi.getOptionsList(controller.signal),
      menuApi.getMenus(controller.signal),
    ])
    // 2. 切换记录后丢弃旧请求，防止授权信息串到其他记录。
    if (controller.signal.aborted) {
      return
    }
    id.value = row.roleId
    revision.value = current.revision
    permissions.value = dictionary
    menus.value = flattenMenus(menuResult.data)
    permissionIds.value = [...current.data.permissionIds]
    menuIds.value = [...current.data.menuIds]
    grantsDialog.value = true
  } catch (failure) {
    if (failure?.name === 'AbortError' || controller.signal.aborted) {
      return
    }
    ElMessage.error(failure.message)
  }
}

/**
 * 保存角色授权。
 * @returns {Promise<void>}
 */
async function saveGrants() {
  if (saving.value) {
    return
  }
  formError.value = ''
  saving.value = true
  try {
    await roleApi.updateGrants(id.value, {
      permissionIds: [...permissionIds.value],
      menuIds: [...menuIds.value],
    }, revision.value)
    grantsDialog.value = false
    ElMessage.success('角色授权已更新，受影响会话需重新登录')
    load()
  } catch (failure) {
    reportFormError(failure)
  } finally {
    saving.value = false
  }
}

/**
 * 确认后删除记录。
 * @param {Object} row 当前记录
 * @returns {Promise<void>}
 */
async function remove(row) {
  if (deleting.value || batch.value?.busy) {
    return
  }
  deleting.value = true
  try {
    // 1. 删除前确认对象及影响范围。
    await ElMessageBox.confirm(
      `删除角色「${row.roleName}」？已分配用户将失去此角色的授权。`,
      '删除角色',
      { confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    deleting.value = false
    return
  }
  try {
    const payload = await prepareBatch(roleApi.resource, 'roleId', [row])
    // 2. 确认后通过批量接口提交当前记录。
    await roleApi.deleteBatch(payload)
    ElMessage.success('角色已删除')
    load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    deleting.value = false
  }
}
onMounted(load)

/**
 * 切换顶部角色状态分栏并立即查询第一页。
 * @param {number|''} status 状态筛选值，空串表示全部
 * @returns {void}
 */
function switchStatus(status) {
  filters.status = status
  load(true)
}

const batch = ref(null)
const batchTable = ref(null)
const batchActions = computed(() => {
  const actions = []
  if (can('sys:role:update')) {
    actions.push(
      {
        label: '批量启用', type: 'success', ...batchStatus, body: { status: 1 },
      },
      {
        label: '批量禁用', type: 'warning', ...batchStatus, body: { status: 0 }, warning: '状态变化，相关用户的会话将被撤销，必须保留至少一个有效管理员。',
      },
    )
  }
  if (can('sys:role:delete')) {
    actions.push({
      label: '批量删除',
      path: 'batch-delete',
      danger: true,
      warning: '用户将失去所选角色授权，受影响账号需要重新登录。',
    })
  }
  return actions
})
</script>

<template>
  <section>
    <div class="page-header">
      <div>
        <h1>角色管理</h1>
      </div>
      <el-button v-if="can('sys:role:create')" type="primary" @click="edit()">
        <AdminIcon name="plus" />
        创建角色
      </el-button>
    </div>
    <div class="page-tabs">
      <button
        v-for="tab in [
          { value: '', label: '全部角色' },
          { value: 1, label: '已启用' },
          { value: 0, label: '已禁用' },
        ]"
        :key="String(tab.value)"
        :class="{ active: filters.status === tab.value }"
        @click="switchStatus(tab.value)"
      >
        {{ tab.label }}
      </button>
    </div>
    <el-card class="filter-card" shadow="never">
      <form class="filter-form" @submit.prevent="load(true)">
        <el-input
          v-model="filters.keyword"
          aria-label="角色关键词"
          placeholder="搜索角色名称或编码"
          maxlength="100"
          clearable
        />
        <el-button native-type="submit" type="primary">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </form>
    </el-card>
    <RequestError :message="error" @retry="load()" />
    <el-card shadow="never">
      <div class="card-heading">
        <h2>角色列表</h2>
        <el-button class="action-icon-button" aria-label="刷新列表" @click="load()">
          <AdminIcon name="refresh" />
        </el-button>
      </div>
            <BatchActions
        ref="batch" :resource="roleApi.resource" id-key="roleId"
        :rows="rows" :table="batchTable" :actions="batchActions"
        :disabled="loading || !!error || deleting" @completed="load()"
        :selectable="row => !['admin', 'author', 'member'].includes(row.roleCode)"
      />
      <el-table
        ref="batchTable"
        @selection-change="batch?.select"
        v-if="!error"
        v-loading="loading || deleting || batch?.busy"
        :data="rows"
        row-key="roleId"
        border
        stripe
        empty-text="暂无角色"
      >
        <el-table-column v-if="batchActions.length" type="selection" width="48" fixed="left" :selectable="batch?.selectable" />
        <el-table-column prop="roleName" label="角色名称" min-width="160" />
        <el-table-column prop="roleCode" label="角色编码" min-width="140" />
        <el-table-column prop="description" label="说明" min-width="220" show-overflow-tooltip />
        <el-table-column label="数据范围" width="140">
          <template #default="{ row }">
            <AdminBadge :tone="row.dataScope === 'ALL' ? 'violet' : 'blue'">
              {{ row.dataScope === 'ALL' ? '全部数据' : '本人数据' }}
            </AdminBadge>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }"><StatusTag :value="row.status" kind="enabled" /></template>
        </el-table-column>
        <el-table-column label="操作" align="right" width="240">
          <template #default="{ row }">
            <RowStatusActions :row="row" :actions="batchActions" :batch="batch" :disabled="loading" />
            <el-button type="primary" v-if="can('sys:role:update')" link @click="edit(row)">编辑</el-button>
            <RowMoreActions :items="[
              {
                label: '授权',
                allowed: can('sys:role:grant') && can('sys:permission:query') && can('sys:menu:query'),
                run: () => grant(row),
              },
              {
                label: '删除',
                allowed: can('sys:role:delete'),
                run: () => remove(row),
                danger: true,
              },
            ]" />
          </template>
        </el-table-column>
      </el-table>
      <ListPager
        :page="page"
        :page-size="pageSize"
        :total="total"
        :total-pages="totalPages"
        :loading="loading"
        @change="changePage"
        @size-change="changePageSize"
      />
    </el-card>
    <el-dialog
      v-model="dialog"
      :title="id ? '编辑角色' : '创建角色'"
      width="580px"
      :close-on-click-modal="false"
      :show-close="!saving"
      :close-on-press-escape="!saving"
    >
      <form class="edit-form" @submit.prevent="save">
        <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
        <label>
          角色编码
          <el-input
            v-model="form.roleCode"
            required
            :disabled="Boolean(id)"
            pattern="[a-z][a-z0-9_]{0,63}"
            maxlength="64"
          />
        </label>
        <label>
          角色名称
          <el-input v-model="form.roleName" required maxlength="64" />
        </label>
        <label>
          说明
          <el-input v-model="form.description" type="textarea" maxlength="255" />
        </label>
        <label>
          数据范围
          <el-radio-group v-model="form.dataScope">
            <el-radio value="SELF">本人 SELF</el-radio>
            <el-radio value="ALL">全部 ALL</el-radio>
          </el-radio-group>
        </label>
        <label>
          启用角色
          <el-switch
            v-model="form.status"
            :active-value="1"
            :inactive-value="0"
            :disabled="saving || (Boolean(id) && !can('sys:role:update'))"
          />
        </label>
        <div class="dialog-actions">
          <el-button :disabled="saving" @click="dialog = false">取消</el-button>
          <el-button type="primary" native-type="submit" :loading="saving">保存角色</el-button>
        </div>
      </form>
    </el-dialog>
    <el-dialog
      v-model="grantsDialog"
      title="配置角色权限与菜单"
      width="800px"
      :close-on-click-modal="false"
      :show-close="!saving"
      :close-on-press-escape="!saving"
    >
      <form class="edit-form" @submit.prevent="saveGrants">
        <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
        <el-alert
          title="权限与菜单分别授权。选择页面或按钮后，须同时选择其对应权限；保存会整体替换，禁用项需移除。"
          type="info"
          :closable="false"
        />
        <label>
          接口权限
          <el-select
            v-model="permissionIds"
            multiple
            filterable
            aria-label="接口权限"
            collapse-tags
            :max-collapse-tags="8"
          >
            <el-option
              v-for="permission in permissions"
              :key="permission.permissionId"
              :value="permission.permissionId"
              :label="`${permission.permissionName} · ${permission.permissionCode}${permission.status ? '' : '（禁用）'}`"
              :disabled="
                permission.status !== 1 && !permissionIds.includes(permission.permissionId)
              "
            />
          </el-select>
        </label>
        <label>
          菜单与按钮
          <el-select
            v-model="menuIds"
            multiple
            filterable
            aria-label="菜单与按钮"
            collapse-tags
            :max-collapse-tags="8"
          >
            <el-option
              v-for="menu in menus"
              :key="menu.menuId"
              :value="menu.menuId"
              :label="`${menu.menuName} · ${menu.menuType}${menu.permissionCode ? ` · ${menu.permissionCode}` : ''}${menu.status ? '' : '（禁用）'}`"
              :disabled="menu.status !== 1 && !menuIds.includes(menu.menuId)"
            />
          </el-select>
        </label>
        <div class="dialog-actions">
          <el-button :disabled="saving" @click="grantsDialog = false">取消</el-button>
          <el-button type="primary" native-type="submit" :loading="saving">保存授权</el-button>
        </div>
      </form>
    </el-dialog>
  </section>
</template>
