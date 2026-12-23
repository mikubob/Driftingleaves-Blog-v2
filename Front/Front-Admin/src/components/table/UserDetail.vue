<script setup>
/**
 * 用户详情弹窗组件 - 展示指定后台用户的基本资料、账号状态、角色分配及最近登录记录
 * 基于通用 ResourceDetail 组件异步拉取用户详情，并将密码设置情况、角色启停标签与头像预览结构化呈现。
 */
import * as userApi from '@/api/user.js'
import { formatTime } from '@/utils/format.js'
import ImagePreview from '@/components/media/ImagePreview.vue'
import ResourceDetail from '@/components/common/ResourceDetail.vue'
import StatusTag from '@/components/common/StatusTag.vue'
import AdminBadge from '@/components/common/AdminBadge.vue'

// 组件入参：userId 为待查询的用户主键 ID
defineProps({ userId: { type: String, required: true } })

// 对外事件：close 在用户关闭详情弹窗时通知父列表清理激活态
defineEmits(['close'])
</script>

<template>
  <ResourceDetail
    :path="`${userApi.resource}/${userId}`"
    title="用户详情"
    width="680px"
    label-width="120px"
    loading-text="正在加载用户详情…"
    @close="$emit('close')"
  >
    <template #default="{ detail }">
      <el-descriptions-item label="用户 ID">{{ detail.userId }}</el-descriptions-item>
      <el-descriptions-item label="用户名">{{ detail.username }}</el-descriptions-item>
      <el-descriptions-item label="昵称">{{ detail.nickname }}</el-descriptions-item>
      <el-descriptions-item label="头像">
        <ImagePreview v-if="detail.avatar" :src="detail.avatar" alt="用户头像" />
        <span v-else>未设置</span>
      </el-descriptions-item>
      <el-descriptions-item label="联系邮箱">{{ detail.email || '未设置' }}</el-descriptions-item>
      <el-descriptions-item label="个人简介">
        <p class="user-intro">{{ detail.intro || '未填写' }}</p>
      </el-descriptions-item>
      <el-descriptions-item label="账号状态">
        <StatusTag :value="detail.status" kind="enabled" />
      </el-descriptions-item>
      <el-descriptions-item label="本站密码">{{ detail.hasPassword ? '已设置' : '未设置' }}</el-descriptions-item>
      <el-descriptions-item label="已分配角色">
        <div v-if="detail.roles.length" class="user-roles">
          <AdminBadge
            v-for="role in detail.roles"
            :key="role.roleId"
            :tone="role.status === 1 ? 'violet' : 'red'"
          >
            {{ role.roleName }}（{{ role.roleCode }} / ID：{{ role.roleId }}）{{ role.status === 0 ? '（已禁用）' : '' }}
          </AdminBadge>
        </div>
        <span v-else>未分配角色</span>
      </el-descriptions-item>
      <el-descriptions-item label="最近登录">{{ formatTime(detail.lastLoginTime) }}</el-descriptions-item>
      <el-descriptions-item label="最近登录 IP">{{ detail.lastLoginIp || '—' }}</el-descriptions-item>
      <el-descriptions-item label="最近登录地域">{{ detail.lastLoginLocation || '未知' }}</el-descriptions-item>
      <el-descriptions-item label="创建时间">{{ formatTime(detail.createTime) }}</el-descriptions-item>
      <el-descriptions-item label="更新时间">{{ formatTime(detail.updateTime) }}</el-descriptions-item>
    </template>
  </ResourceDetail>
</template>

<style scoped>
.user-intro {
  margin: 0;
  white-space: pre-wrap;
}
.user-roles {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.user-roles :deep(.status-tag) {
  max-width: 100%;
  height: auto;
  min-height: 24px;
  padding: 4px 8px;
  line-height: 1.5;
  white-space: normal;
}
</style>
