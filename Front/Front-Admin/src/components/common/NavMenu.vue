<script setup>
import { useRoute } from 'vue-router'
import AdminIcon from '@/components/common/AdminIcon.vue'
import { pageRegistry } from '@/router/navigation.js'
defineProps({ nodes: { type: Array, required: true } })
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
