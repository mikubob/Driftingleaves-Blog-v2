<script setup>
import RowMoreActions from '../components/RowMoreActions.vue'
import { onBeforeUnmount, onDeactivated, onMounted, reactive, ref, computed } from 'vue'
import {
  ElAlert,
  ElButton,
  ElCard,
  ElDialog,
  ElInput,
  ElMessage,
  ElMessageBox,
  ElOption,
  ElRadio,
  ElRadioGroup,
  ElSelect,
  ElSwitch,
  ElTable,
  ElTableColumn,
} from 'element-plus'
import 'element-plus/es/components/alert/style/css'
import 'element-plus/es/components/button/style/css'
import 'element-plus/es/components/card/style/css'
import 'element-plus/es/components/dialog/style/css'
import 'element-plus/es/components/input/style/css'
import 'element-plus/es/components/message/style/css'
import 'element-plus/es/components/message-box/style/css'
import 'element-plus/es/components/option/style/css'
import 'element-plus/es/components/radio/style/css'
import 'element-plus/es/components/radio-group/style/css'
import 'element-plus/es/components/select/style/css'
import 'element-plus/es/components/switch/style/css'
import 'element-plus/es/components/table/style/css'
import 'element-plus/es/components/table-column/style/css'
import { getOptions, request } from '../api.js'
import { prepareBatch, syncRowStatus } from '../batch.js'
import { can } from '../session.js'
import { flattenMenus } from '../navigation.js'
import { nullable } from '../form.js'
import { useList } from '../composables/useList.js'
import ListPager from '../components/ListPager.vue'
import RequestError from '../components/RequestError.vue'
import BatchActions from '../components/BatchActions.vue'
import RowStatusActions from '../components/RowStatusActions.vue'
import StatusTag from '../components/StatusTag.vue'
import AdminBadge from '../components/AdminBadge.vue'
import AdminIcon from '../components/AdminIcon.vue'

const {
  filters, rows, page, pageSize, total, totalPages, loading, error, load, reset, changePage, changePageSize,
} = useList(
  '/admin/roles',
  { keyword: '', status: '' },
)
const dialog = ref(false)
const grantsDialog = ref(false)
const saving = ref(false)
const id = ref('')
const revision = ref('')
const initialStatus = ref(1)
const permissions = ref([])
const menus = ref([])
const permissionIds = ref([])
const menuIds = ref([])
const form = reactive({ roleCode: '', roleName: '', description: '', dataScope: 'SELF', status: 1 })

let editController

/** 取消未完成的角色详情或授权拉取请求，防止快速切换记录时旧响应覆盖表单。 */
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
      roleCode: '',
      roleName: '',
      description: '',
      dataScope: 'SELF',
      status: 1,
    })
    dialog.value = true
    return
  }
  const controller = new AbortController()
  editController = controller
  try {
    const result = await request(`/admin/roles/${row.roleId}`, { signal: controller.signal })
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

async function save() {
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
    const saved = await request(id.value ? `/admin/roles/${id.value}` : '/admin/roles', {
      method: id.value ? 'PUT' : 'POST',
      revision: id.value ? revision.value : undefined,
      body,
    })
    if (saved?.revision) {
      revision.value = saved.revision
    }
    if (id.value && form.status !== initialStatus.value) {
      await syncRowStatus('/admin/roles', 'roleId', id.value, saved?.revision, 'batch-status', {
        status: form.status,
      })
      initialStatus.value = form.status
    }
    dialog.value = false
    ElMessage.success('角色已保存')
    load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    saving.value = false
  }
}

async function grant(row) {
  cancelEditLoad()
  const controller = new AbortController()
  editController = controller
  try {
    const [current, dictionary, menuResult] = await Promise.all([
      request(`/admin/roles/${row.roleId}`, { signal: controller.signal }),
      getOptions('/admin/permissions', {}, controller.signal),
      request('/admin/menus', { signal: controller.signal }),
    ])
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

async function saveGrants() {
  saving.value = true
  try {
    await request(`/admin/roles/${id.value}/grants`, {
      method: 'PUT',
      revision: revision.value,
      body: { permissionIds: [...permissionIds.value], menuIds: [...menuIds.value] },
    })
    grantsDialog.value = false
    ElMessage.success('角色授权已更新，受影响会话需重新登录')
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
      `删除角色「${row.roleName}」？已分配用户将失去此角色的授权。`,
      '删除角色',
      { confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    const payload = await prepareBatch('/admin/roles', 'roleId', [row])
    await request('/admin/roles/batch-delete', { method: 'POST', body: payload })
    ElMessage.success('角色已删除')
    load()
  } catch (failure) {
    ElMessage.error(failure.message)
  }
}
onMounted(load)

/** 切换顶部角色状态分栏并立即查询第一页。 */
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
        label: '批量启用', type: 'success', path: 'batch-status', method: 'PUT', body: { status: 1 },
      },
      {
        label: '批量禁用', type: 'warning', path: 'batch-status', method: 'PUT', body: { status: 0 }, warning: '状态变化，相关用户的会话将被撤销，必须保留至少一个有效管理员。',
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
        ref="batch" resource="/admin/roles" id-key="roleId"
        :rows="rows" :table="batchTable" :actions="batchActions"
        :disabled="loading || !!error" @completed="load()"
        :selectable="row => !['admin', 'author', 'member'].includes(row.roleCode)"
      />
      <el-table
        ref="batchTable"
        @selection-change="batch?.select"
        v-if="!error"
        v-loading="loading || batch?.busy"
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
    >
      <form class="edit-form" @submit.prevent="save">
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
            :disabled="Boolean(id) && !can('sys:role:update')"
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
    >
      <form class="edit-form" @submit.prevent="saveGrants">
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
