<script setup>
/**
 * 管理端图标组件 - 按图标语义名统一渲染字体图标或 Element Plus 图标
 * 优先匹配本地 iconfont 字体类名，未命中时回退至已登记的 Element Plus 图标或默认文档图标，供菜单与操作按钮复用。
 */
import { computed } from 'vue'
import {
  Document,
  Refresh,
  MoreFilled,
  PriceTag,
  House,
  Share,
  Suitcase,
  Medal,
  UserFilled,
} from '@element-plus/icons-vue'

// 组件入参：name 为约定的图标名称
const props = defineProps({ name: String })

// 本地 iconfont 字体图标映射表
const iconFonts = {
  chart: 'icon-yibiaopan',
  document: 'icon-bianjiwenzhang_huaban',
  folder: 'icon-folder',
  chat: 'icon-comment',
  message: 'icon-liuyan',
  link: 'icon-link',
  picture: 'icon-image-fill',
  music: 'icon-music',
  mail: 'icon-rss',
  user: 'icon-user',
  lock: 'icon-lock',
  menu: 'icon-guanliduan',
  key: 'icon-shield',
  setting: 'icon-setting',
  log: 'icon-wj-rz',
  eye: 'icon-eye',
  left: 'icon-arrow-left-bold',
  right: 'icon-arrow-right-bold',
  logout: 'icon-logout',
  plus: 'icon-plus',
  search: 'icon-search',
  edit: 'icon-bianjiwenzhang_huaban',
  delete: 'icon-delete',
}

// 解析对应的字体图标类名，不存在时返回 null 以转入组件图标分支
const fontClass = computed(() => Object.hasOwn(iconFonts, props.name) ? iconFonts[props.name] : null)

// Element Plus 组件图标映射表
const icons = {
  tag: PriceTag,
  home: House,
  share: Share,
  briefcase: Suitcase,
  medal: Medal,
  visitor: UserFilled,
  refresh: Refresh,
  more: MoreFilled,
}

// 解析要渲染的 Element Plus 图标组件，未知名称兜底使用 Document
const icon = computed(() => Object.hasOwn(icons, props.name) ? icons[props.name] : Document)
</script>

<template>
  <span v-if="fontClass" :class="['iconfont', fontClass]" aria-hidden="true" />
  <el-icon v-else aria-hidden="true"><component :is="icon" /></el-icon>
</template>
