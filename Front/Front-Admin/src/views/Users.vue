<script setup>
import { useFormError } from '@/composables/useFormError.js'
import { useLatestRequest } from '@/composables/useLatestRequest.js'
import * as userApi from '@/api/user.js'
import * as roleApi from '@/api/role.js'
import RowMoreActions from '@/components/table/RowMoreActions.vue'
import AccountEmailField from '@/components/form/AccountEmailField.vue'
import DisplayImageField from '@/components/form/DisplayImageField.vue'
import UserDetail from '@/components/table/UserDetail.vue'
import { computed, onBeforeUnmount, onDeactivated, onMounted, reactive, ref } from 'vue'
import { can } from '@/stores/session.js'
import { prepareBatch, syncRowStatus, batchEnable, batchDisable } from '@/utils/batch.js'
import { formatTime } from '@/utils/format.js'
import { nullable, validatePassword } from '@/utils/form.js'
import { useList } from '@/composables/useList.js'
import ListPager from '@/components/common/ListPager.vue'
import BatchActions from '@/components/table/BatchActions.vue'
import RowStatusActions from '@/components/table/RowStatusActions.vue'
import RequestError from '@/components/common/RequestError.vue'
import StatusTag from '@/components/common/StatusTag.vue'
import AdminIcon from '@/components/common/AdminIcon.vue'

const { formError, reportFormError } = useFormError()

const {
  filters, rows, page, pageSize, total, totalPages, loading, error, load, reset, changePage, changePageSize,
} = useList(
  userApi.resource,
  { keyword: '', status: '', roleId: '' },
)
const batch = ref(null)
const batchTable = ref(null)
const deleting = ref(false)
const batchActions = computed(() => {
  const actions = []
  if (can('sys:user:update')) {
    actions.push(
      {
        label: '批量启用', type: 'success', ...batchEnable, targetStatus: 1,
      },
      {
        label: '批量禁用', type: 'warning', ...batchDisable, targetStatus: 0,
        warning: '将撤销目标账号的全部会话，必须保留至少一个有效管理员。',
      },
    )
  }
  if (can('sys:user:delete')) {
    actions.push({
      label: '批量删除', path: 'batch-delete', danger: true,
      warning: '用户及角色、绑定、点赞和订阅将永久删除。存在内容引用或会失去最后管理员时整批拒绝。',
    })
  }
  return actions
})
const detailUserId = ref('')
const dialog = ref(false)
const roleDialog = ref(false)
const saving = ref(false)
const uploading = ref(false)
const id = ref('')
const revision = ref('')
const initialStatus = ref(1)
const initialEmail = ref('')
const roles = ref([])
const roleIds = ref([])
const form = reactive({
  username: '',
  password: '',
  nickname: '',
  email: '',
  emailCode: '',
  avatar: '',
  intro: '',
  status: 1,
})

let editController

/**
 * 取消未完成的用户详情或角色拉取请求，防止快速切换记录时旧响应覆盖表单。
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
  form.password = ''
  form.emailCode = ''
  if (!row) {
    id.value = ''
    revision.value = ''
    initialStatus.value = 1
    initialEmail.value = ''
    Object.assign(form, {
      username: '',
      password: '',
      nickname: '',
      email: '',
      avatar: '',
      intro: '',
      status: 1,
    })
    dialog.value = true
    return
  }
  // 2. 编辑时只回填当前请求的详情和版本，忽略已取消的响应。
  const controller = new AbortController()
  editController = controller
  try {
    const result = await userApi.getDetail(row.userId, controller.signal)
    if (controller.signal.aborted) {
      return
    }
    id.value = row.userId
    revision.value = result.revision
    const user = result.data
    initialStatus.value = user.status
    initialEmail.value = user.email || ''
    Object.assign(form, {
      username: user.username,
      nickname: user.nickname,
      email: user.email || '',
      avatar: user.avatar || '',
      intro: user.intro || '',
      status: user.status,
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
 * 保存用户。
 * @returns {Promise<void>}
 */
async function save() {
  if (saving.value || uploading.value) {
    return
  }
  formError.value = ''
  if (!id.value && !validatePassword(form.password)) {
    formError.value = '密码须为 8–64 个字符且 UTF-8 不超过 72 字节。'
    return
  }
  saving.value = true
  try {
    const body = {
      nickname: form.nickname,
      email: nullable(form.email),
      avatar: nullable(form.avatar),
      intro: nullable(form.intro),
    }
    if (!id.value) {
      body.status = form.status
      body.username = form.username
      body.password = form.password
    } else if (form.emailCode) {
      body.emailCode = form.emailCode
    }
    // 1. 先保存资料，编辑时用详情版本检查并发修改。
    const saved = await userApi.save(id.value, body, revision.value)
    revision.value = saved.revision
    initialEmail.value = saved.data.email || ''
    form.email = initialEmail.value
    form.emailCode = ''
    if (id.value && form.status !== initialStatus.value) {
      // 2. 状态有变化才单独更新，仅使用本次保存返回的版本。
      await syncRowStatus(
        userApi.resource,
        id.value,
        saved.revision,
        form.status === 1 ? 'batch-enable' : 'batch-disable',
      )
      initialStatus.value = form.status
    }
    form.password = ''
    dialog.value = false
    ElMessage.success('用户资料已保存')
    load()
  } catch (failure) {
    reportFormError(failure)
  } finally {
    saving.value = false
  }
}

/**
 * 打开用户角色分配表单。
 * @param {Object} row 当前记录
 * @returns {Promise<void>}
 */
async function assignRoles(row) {
  formError.value = ''
  if (saving.value) {
    return
  }
  cancelEditLoad()
  const controller = new AbortController()
  editController = controller
  try {
    // 1. 同时读取当前授权和候选项，保留已分配的标识。
    const [current, options] = await Promise.all([
      userApi.getDetail(row.userId, controller.signal),
      roleApi.getOptionsList(controller.signal),
    ])
    // 2. 切换记录后丢弃旧请求，防止授权信息串到其他记录。
    if (controller.signal.aborted) {
      return
    }
    id.value = row.userId
    revision.value = current.revision
    cancelRoles()
    rolesError.value = ''
    roles.value = options
    roleIds.value = [...current.data.roleIds]
    roleDialog.value = true
  } catch (failure) {
    if (failure?.name === 'AbortError' || controller.signal.aborted) {
      return
    }
    ElMessage.error(failure.message)
  }
}

/**
 * 保存用户角色。
 * @returns {Promise<void>}
 */
async function saveRoles() {
  if (saving.value) {
    return
  }
  formError.value = ''
  saving.value = true
  try {
    await userApi.updateRoles(id.value, { roleIds: [...roleIds.value] }, revision.value)
    roleDialog.value = false
    ElMessage.success('用户角色已更新，受影响会话需重新登录')
    load()
  } catch (failure) {
    reportFormError(failure)
  } finally {
    saving.value = false
  }
}

/**
 * 单个删除也使用批量接口，先取得版本再确认，失败时保留当前列表。
 * @param {Object} row 当前记录
 * @returns {Promise<void>}
 */
async function remove(row) {
  if (deleting.value || batch.value?.busy) {
    return
  }
  deleting.value = true
  try {
    const body = await prepareBatch(userApi.resource, 'userId', [row])
    try {
      // 1. 确认删除对象及影响范围。
      await ElMessageBox.confirm(
        `永久删除用户「${row.nickname}」（${row.username}）？角色、绑定、点赞和订阅将一并删除；存在内容引用时无法删除。`,
        '删除用户',
        { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning' },
      )
    } catch {
      return
    }
    // 2. 使用批量删除接口处理单条记录。
    await userApi.deleteBatch(body)
    ElMessage.success('用户已删除')
    await load()
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    deleting.value = false
  }
}

const { run: queryRoles, loading: rolesLoading, error: rolesError, cancel: cancelRoles } = useLatestRequest()

/** 筛选项与角色授权共用字典，打开授权时以最新的授权查询为准。 */
function loadRoles() {
  if (can('sys:role:query')) {
    return queryRoles(roleApi.getOptionsList, (options) => {
      roles.value = options
    })
  }
}

onMounted(() => {
  load()
  loadRoles()
})

/**
 * 切换顶部账号状态分栏并立即查询第一页。
 * @param {number|''} status 状态筛选值，空串表示全部
 * @returns {void}
 */
function switchStatus(status) {
  filters.status = status
  load(true)
}
</script>

<template>
  <section>
    <div class="page-header">
      <div>
        <h1>用户管理</h1>
      </div>
      <el-button v-if="can('sys:user:create')" type="primary" @click="edit()">
        <AdminIcon name="plus" />
        创建用户
      </el-button>
    </div>
    <div class="page-tabs">
      <button
        v-for="tab in [
          { value: '', label: '全部用户' },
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
          aria-label="用户关键词"
          placeholder="搜索用户名、昵称或邮箱"
          maxlength="100"
          clearable
        />
        <el-select
          v-if="can('sys:role:query')"
          v-model="filters.roleId"
          aria-label="角色"
          :loading="rolesLoading"
          :disabled="!!rolesError"
          placeholder="全部角色"
          clearable
          filterable
        >
          <el-option
            v-for="role in roles"
            :key="role.roleId"
            :label="role.roleName"
            :value="role.roleId"
          />
        </el-select>
        <el-button type="primary" native-type="submit">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </form>
      <div v-if="rolesError" role="alert">
        筛选选项加载失败，{{ rolesError }}
        <el-button link @click="loadRoles">重试</el-button>
      </div>
    </el-card>
    <RequestError :message="error" @retry="load()" />
    <el-card shadow="never">
      <div class="card-heading">
        <h2>用户列表</h2>
        <div class="heading-actions">
          <span class="muted-text">停用账号将撤销该账号的全部会话</span>
          <el-button class="action-icon-button" aria-label="刷新列表" @click="load()">
            <AdminIcon name="refresh" />
          </el-button>
        </div>
      </div>
      <BatchActions
        ref="batch"
        :resource="userApi.resource"
        id-key="userId"
        :rows="rows"
        :table="batchTable"
        :actions="batchActions"
        :disabled="loading || !!error || deleting"
        @completed="load()"
      />
      <el-table
        ref="batchTable"
        v-if="!error"
        v-loading="loading || deleting || batch?.busy"
        @selection-change="batch?.select"
        :data="rows"
        row-key="userId"
        border
        stripe
        empty-text="暂无用户"
      >
        <el-table-column
          v-if="batchActions.length"
          type="selection"
          width="48"
          fixed="left"
          :selectable="batch?.selectable"
        />
        <el-table-column label="用户" min-width="180">
          <template #default="{ row }">
            <strong>{{ row.nickname }}</strong>
            <p class="table-secondary">{{ row.username }}</p>
          </template>
        </el-table-column>
        <el-table-column prop="userId" label="用户 ID" min-width="180" />
        <el-table-column prop="email" label="联系邮箱" min-width="210" show-overflow-tooltip />
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }"><StatusTag :value="row.status" kind="enabled" /></template>
        </el-table-column>
        <el-table-column label="最近登录" width="180">
          <template #default="{ row }">{{ formatTime(row.lastLoginTime) }}</template>
        </el-table-column>
        <el-table-column label="最近登录 IP" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">{{ row.lastLoginIp || '—' }}</template>
        </el-table-column>
        <el-table-column label="最近登录地域" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">{{ row.lastLoginLocation || '未知' }}</template>
        </el-table-column>
        <el-table-column label="操作" align="right" width="320">
          <template #default="{ row }">
            <el-button
              type="primary"
              v-if="can('sys:user:update')"
              link
              :disabled="deleting || batch?.busy"
              @click="edit(row)"
            >编辑</el-button>
            <RowStatusActions
              :row="row"
              :actions="batchActions"
              :batch="batch"
              :target-label="`用户「${row.username}」`"
              :disabled="loading || deleting"
            />
            <RowMoreActions :items="[
              {
                label: '详情',
                allowed: can('sys:user:query'),
                run: () => detailUserId = row.userId,
                disabled: deleting || batch?.busy,
              },
              {
                label: '分配角色',
                allowed: can('sys:user:assignRole') && can('sys:role:query'),
                run: () => assignRoles(row),
                disabled: deleting || batch?.busy,
              },
              {
                label: '删除',
                allowed: can('sys:user:delete'),
                run: () => remove(row),
                danger: true,
                disabled: deleting || batch?.busy,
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
    <UserDetail
      v-if="detailUserId"
      :key="detailUserId"
      :user-id="detailUserId"
      @close="detailUserId = ''"
    />
    <el-dialog
      v-model="dialog"
      :title="id ? '编辑用户' : '创建用户'"
      width="600px"
      :close-on-click-modal="false"
      :show-close="!saving && !uploading"
      :close-on-press-escape="!saving && !uploading"
      @closed="form.password = ''"
    >
      <form class="edit-form" @submit.prevent="save">
        <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
        <label>
          用户名
          <el-input
            v-model="form.username"
            :disabled="Boolean(id)"
            required
            minlength="3"
            maxlength="64"
            pattern="[A-Za-z0-9_]{3,64}"
            autocomplete="off"
          />
        </label>
        <label v-if="!id">
          初始密码
          <el-input
            v-model="form.password"
            type="password"
            show-password
            required
            autocomplete="new-password"
          />
        </label>
        <label>
          昵称
          <el-input v-model="form.nickname" required maxlength="64" />
        </label>
        <AccountEmailField
          v-if="id"
          :key="id"
          v-model="form.email"
          v-model:code="form.emailCode"
          :current-email="initialEmail"
          :code-path="`${userApi.resource}/${id}/email-change-code`"
          :disabled="saving"
        />
        <label v-else>
          绑定邮箱
          <el-input v-model="form.email" type="email" maxlength="254" />
        </label>
        <DisplayImageField
          usage="AVATAR"
          v-model="form.avatar"
          v-model:uploading="uploading"
          label="头像地址"
          :disabled="saving"
        />
        <label>
          个人简介
          <el-input v-model="form.intro" type="textarea" :rows="3" maxlength="500" />
        </label>
        <label>
          启用账号
          <el-switch
            v-model="form.status"
            :active-value="1"
            :inactive-value="0"
            :disabled="saving || (Boolean(id) && !can('sys:user:update'))"
          />
        </label>
        <div class="dialog-actions">
          <el-button :disabled="saving || uploading" @click="dialog = false">取消</el-button>
          <el-button type="primary" native-type="submit" :loading="saving" :disabled="uploading">保存用户</el-button>
        </div>
      </form>
    </el-dialog>
    <el-dialog
      v-model="roleDialog"
      title="分配用户角色"
      width="600px"
      :close-on-click-modal="false"
      :show-close="!saving"
      :close-on-press-escape="!saving"
    >
      <form class="edit-form" @submit.prevent="saveRoles">
        <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
        <p class="muted-text">
          整体替换当前角色，清空选择将移除全部角色。禁用角色需取消后才能保存。
        </p>
        <el-select v-model="roleIds" multiple filterable aria-label="用户角色">
          <el-option
            v-for="role in roles"
            :key="role.roleId"
            :label="`${role.roleName}${role.status ? '' : '（已禁用）'}`"
            :value="role.roleId"
            :disabled="role.status !== 1 && !roleIds.includes(role.roleId)"
          />
        </el-select>
        <div class="dialog-actions">
          <el-button :disabled="saving" @click="roleDialog = false">取消</el-button>
          <el-button type="primary" native-type="submit" :loading="saving">保存角色</el-button>
        </div>
      </form>
    </el-dialog>
  </section>
</template>
