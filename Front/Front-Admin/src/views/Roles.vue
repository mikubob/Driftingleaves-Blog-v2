<script setup>
/**
 * 角色管理页面 - 提供后台系统角色的展示、维护与权限菜单授权界面
 * 支持按启用状态分栏和关键词筛选，提供角色新建/编辑弹窗、接口权限与菜单/按钮授权弹窗以及受内置角色保护的批量启用/禁用/删除操作。
 */
import { nullable, useFormError } from '@/utils/form.js'
import * as permissionApi from '@/api/permission.js'
import * as roleApi from '@/api/role.js'
import * as menuApi from '@/api/menu.js'
import RowMoreActions from '@/components/table/RowMoreActions.vue'
import { onMounted, reactive, ref, computed } from 'vue'
import { prepareBatch, syncRowStatus, batchStatus } from '@/utils/batch.js'
import { can } from '@/stores/session.js'
import { flattenMenus } from '@/router/navigation.js'
import { useDialogRequest, useList } from '@/composables/useList.js'
import ListPager from '@/components/common/ListPager.vue'
import RequestError from '@/components/common/RequestError.vue'
import BatchActions from '@/components/table/BatchActions.vue'
import RowStatusActions from '@/components/table/RowStatusActions.vue'
import StatusTag from '@/components/common/StatusTag.vue'
import AdminBadge from '@/components/common/AdminBadge.vue'
import AdminIcon from '@/components/common/AdminIcon.vue'

// 表单错误提示与角色分页列表状态
const { formError, reportFormError } = useFormError()
const {
  filters, rows, page, pageSize, total, totalPages, loading, error, load, reset, changePage, changePageSize,
} = useList(
  roleApi.resource,
  { keyword: '', status: '' },
)

// 角色编辑弹窗、授权弹窗、提交/删除锁及授权备选数据
const dialog = ref(false)
const grantsDialog = ref(false)
const saving = ref(false)
const deleting = ref(false)
const id = ref('')
const initialStatus = ref(1)
const permissions = ref([])
const menus = ref([])
const permissionIds = ref([])
const menuIds = ref([])

// 角色基础资料表单模型
const form = reactive({ roleCode: '', roleName: '', description: '', dataScope: 'SELF', status: 1 })

// 编辑与授权弹窗共用详情请求控制器，防止不同记录的并发响应互相串扰
const dialogRequest = useDialogRequest()

/**
 * 打开新建或编辑角色弹窗
 * 新增时初始化默认表单；编辑时按 ID 拉取最新角色详情后回填表单与原始状态。
 *
 * @param {Object} [row] 待编辑的角色行记录，新建时不传
 * @returns {Promise<void>|undefined} 编辑模式返回详情加载 Promise，新建模式无返回值
 */
function edit(row) {
  formError.value = ''
  if (saving.value) {
    return
  }
  // 1. 新建角色：取消未完成详情请求并初始化默认字段
  if (!row) {
    dialogRequest.cancel()
    id.value = ''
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
  // 2. 编辑角色：拉取最新详情后回填表单及原始启用状态
  return dialogRequest.run(
    (signal) => roleApi.getDetail(row.roleId, signal),
    (result) => {
      id.value = row.roleId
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
    },
  )
}

/**
 * 提交保存角色基础资料
 * 新建时随资料提交角色编码和初始状态；编辑时仅在启用状态变更后单独调用状态更新接口。
 *
 * @returns {Promise<void>} 保存完成后的 Promise
 */
async function save() {
  if (saving.value) {
    return
  }
  formError.value = ''
  saving.value = true
  try {
    // 1. 组装基础资料并保存（新建时携带角色编码和启用状态）
    const body = {
      roleName: form.roleName,
      description: nullable(form.description),
      dataScope: form.dataScope,
    }
    if (!id.value) {
      body.status = form.status
      body.roleCode = form.roleCode
    }
    await roleApi.save(id.value, body)
    // 2. 编辑模式下如启用状态变更，单独同步状态字段
    if (id.value && form.status !== initialStatus.value) {
      await syncRowStatus(roleApi.resource, id.value, 'batch-status', {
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
 * 打开角色权限与菜单授权弹窗
 * 并发拉取角色当前授权、全量权限选项和菜单树，并与编辑弹窗共享请求取消通道。
 *
 * @param {Object} row 待授权的角色行记录
 * @returns {Promise<void>|undefined} 授权数据加载请求 Promise
 */
function grant(row) {
  formError.value = ''
  if (saving.value) {
    return
  }
  // 1. 并发查询当前角色授权与全量权限/菜单候选列表
  return dialogRequest.run(
    (signal) =>
      Promise.all([
        roleApi.getDetail(row.roleId, signal),
        permissionApi.getOptionsList(signal),
        menuApi.getMenus(signal),
      ]),
    ([current, dictionary, menuResult]) => {
      // 2. 回填候选项与已勾选的权限 ID / 菜单 ID 后打开授权弹窗
      id.value = row.roleId
      permissions.value = dictionary
      menus.value = flattenMenus(menuResult.data)
      permissionIds.value = [...current.data.permissionIds]
      menuIds.value = [...current.data.menuIds]
      grantsDialog.value = true
    },
  )
}

/**
 * 提交角色权限与菜单授权配置
 * 整体替换当前角色的权限和菜单集合，保存成功后相关用户的现有会话需重新登录生效。
 *
 * @returns {Promise<void>} 授权提交完成后的 Promise
 */
async function saveGrants() {
  if (saving.value) {
    return
  }
  formError.value = ''
  saving.value = true
  try {
    // 1. 提交当前勾选的权限 ID 与菜单 ID 集合
    await roleApi.updateGrants(id.value, {
      permissionIds: [...permissionIds.value],
      menuIds: [...menuIds.value],
    })
    // 2. 关闭授权弹窗、提示会话失效影响并刷新列表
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
 * 二次确认后删除单条角色记录
 * 删除后关联账号会失去该角色授予的全部权限。
 *
 * @param {Object} row 当前角色行记录
 * @returns {Promise<void>} 删除完成后的 Promise
 */
async function remove(row) {
  if (deleting.value || batch.value?.busy) {
    return
  }
  deleting.value = true
  try {
    // 1. 删除前弹窗确认角色名称及已分配用户影响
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
    // 2. 确认后调用批量删除接口清理记录并刷新列表
    const payload = prepareBatch('roleId', [row])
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
 * 切换顶部启用状态分栏并重置到第一页重新查询
 *
 * @param {number|''} status 状态筛选值，空字符串表示全部角色
 * @returns {void}
 */
function switchStatus(status) {
  filters.status = status
  load(true)
}

// 批量操作组件、表格引用及按权限生成的批量启停与删除配置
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
