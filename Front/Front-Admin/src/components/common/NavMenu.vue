<script setup>
/**
 * 侧边导航菜单组件 - 递归渲染后台目录分组与可跳转菜单项
 * 依据菜单节点类型区分目录标题与路由链接，并结合当前路由路径自动高亮激活项与子路径。
 */
import { useRoute } from 'vue-router'
import AdminIcon from '@/components/common/AdminIcon.vue'
import { pageRegistry } from '@/router/navigation.js'

// 组件入参：nodes 为树形菜单节点列表（menuType 为 'D' 时作为分组目录递归展开）
defineProps({ nodes: { type: Array, required: true } })

// 当前路由对象，用于判断菜单链接是否处于激活态
const route = useRoute()
</script>

<template>
  <template v-for="node in nodes" :key="node.menuId">
    <template v-if="node.menuType === 'D'">
      <div class="nav-group-title">{{ node.menuName }}</div>
      <NavMenu :nodes="node.children" />
    </template>
    <router-link
      v-else
      :to="node.path"
      :title="node.menuName"
      :class="[
        'nav-item',
        { active: route.path === node.path || route.path.startsWith(`${node.path}/`) },
      ]"
    >
      <AdminIcon :name="pageRegistry[node.component]?.icon || node.icon" />
      <span class="nav-label">{{ node.menuName }}</span>
    </router-link>
  </template>
</template>
