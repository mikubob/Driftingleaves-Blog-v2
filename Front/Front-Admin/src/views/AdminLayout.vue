<script setup>
/**
 * 后台主布局页面 - 提供管理端侧栏导航、顶部状态栏、主题切换与路由页面容器
 * 根据当前登录会话的菜单与权限动态构建侧边导航树，支持移动端抽屉折叠、深浅主题切换、页面 KeepAlive 缓存及安全退出。
 */
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Moon, Sunny } from '@element-plus/icons-vue'
import { session, logout } from '@/stores/session.js'
import { allowedPages } from '@/router/navigation.js'
import { isDark, toggleTheme } from '@/utils/theme.js'
import NavMenu from '@/components/common/NavMenu.vue'

// 路由实例与侧栏/退出交互状态
const route = useRoute()
const router = useRouter()
const collapsed = ref(false)
const mobileOpen = ref(false)
const loggingOut = ref(false)

// 主题切换按钮的无障碍文案
const themeButtonLabel = computed(() => isDark.value ? '切换浅色主题' : '切换深色主题')

// 根据用户菜单权限与可见配置过滤后的侧栏分组树
const groups = computed(() => {
  // 1. 从当前用户有权限访问的页面中筛选侧栏可见项
  const pages = allowedPages(session.menus, session.capabilities).filter(
    (node) => node.isVisible === 1,
  )
  /**
   * 递归保留可见页面及其非空上级目录分组
   * 过滤禁用、隐藏节点以及下属无可见页面的空目录。
   *
   * @param {Object[]} nodes 菜单节点列表
   * @returns {Object[]} 过滤后的侧栏菜单树
   */
  function visibleGroups(nodes) {
    // 2. 递归遍历目录与页面节点，移除没有可见子项的目录
    const result = []
    for (const node of nodes) {
      if (node.status !== 1 || node.isVisible !== 1) {
        continue
      }
      if (node.menuType === 'D') {
        const children = visibleGroups(node.children || [])
        if (children.length) {
          result.push({ ...node, children })
        }
      } else if (pages.some((page) => page.menuId === node.menuId)) {
        result.push(node)
      }
    }
    return result
  }
  return visibleGroups(session.menus)
})

/**
 * 退出当前后台管理会话并返回登录页
 * 二次确认后调用登出接口撤销服务端会话，再替换路由至登录页。
 *
 * @returns {Promise<void>} 退出流程完成后的 Promise
 */
async function signOut() {
  if (loggingOut.value) {
    return
  }
  loggingOut.value = true
  try {
    // 1. 弹出确认框，用户取消时保持当前页面不变
    await ElMessageBox.confirm('确认退出当前管理会话？', '退出登录', {
      confirmButtonText: '退出',
      cancelButtonText: '取消',
    })
  } catch {
    loggingOut.value = false
    return
  }
  try {
    // 2. 服务端注销成功后再跳转至登录页
    await logout()
    router.replace('/login')
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    loggingOut.value = false
  }
}

// 视口响应式状态，用于区分移动端抽屉与桌面端折叠侧栏
const isMobile = ref(false)

/**
 * 根据当前窗口宽度同步移动端状态
 * 切换回桌面端视口时自动关闭移动端抽屉遮罩。
 *
 * @returns {void}
 */
function syncViewport() {
  isMobile.value = window.matchMedia('(max-width: 768px)').matches
  if (!isMobile.value) {
    mobileOpen.value = false
  }
}

// 开启 keepAlive 的页面组件名缓存集合
const cachedViews = ref([])

// 监听路由变化：切换页面时收起移动端菜单，并按路由元信息收集需缓存的组件名
watch(
  () => route.fullPath,
  () => {
    mobileOpen.value = false
    if (!route.meta.keepAlive) {
      return
    }
    const matched = route.matched[route.matched.length - 1]
    const component = matched?.components?.default
    const name = component?.name || component?.__name
    if (name && !cachedViews.value.includes(name)) {
      cachedViews.value.push(name)
    }
  },
  { immediate: true },
)

// 挂载时初始化视口状态并绑定窗口缩放监听，卸载时移除监听
onMounted(() => {
  syncViewport()
  window.addEventListener('resize', syncViewport, { passive: true })
})
onBeforeUnmount(() => window.removeEventListener('resize', syncViewport))
</script>

<template>
  <div class="admin-shell">
    <a class="skip-link" href="#main-content">跳到主要内容</a>
    <button
      v-show="mobileOpen"
      aria-label="关闭菜单"
      class="sidebar-scrim"
      @click="mobileOpen = false"
    />

    <!-- 左侧菜单 -->
    <aside :class="['sidebar', { collapsed, 'mobile-open': mobileOpen }]" aria-label="后台导航">
      <div class="sidebar-logo">
        <span class="brand-symbol" aria-hidden="true">
          <svg viewBox="0 0 48 48" width="28" height="28">
            <rect width="48" height="48" rx="12" fill="currentColor" />
            <path d="M13 30C10 16 24 11 36 12c1 12-4 26-18 23m-4 1 16-18m-8 9v-8m0 8h8" fill="none" stroke="var(--admin-action-text, #fafafa)" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        </span>
        <span v-if="!collapsed || isMobile" class="logo-text">管理控制台</span>
      </div>

      <nav class="sidebar-nav">
        <NavMenu :nodes="groups" />
      </nav>

      <router-link class="nav-item account-link" to="/account" title="个人资料与安全" active-class="active">
        <span class="iconfont icon-iconfontprofile" aria-hidden="true" />
        <span v-if="!collapsed || isMobile" class="nav-label">个人资料与安全</span>
      </router-link>
      <button
        class="collapse-btn"
        type="button"
        :aria-label="collapsed ? '展开侧栏' : '收起侧栏'"
        :aria-expanded="!collapsed"
        @click="collapsed = !collapsed"
      >
        <span
          aria-hidden="true"
          :class="[
            'iconfont',
            collapsed ? 'icon-arrow-right-bold' : 'icon-arrow-left-bold'
          ]"
        />
      </button>
    </aside>

    <!-- 右侧主区域 -->
    <div class="main-wrapper">
      <!-- 顶部栏 -->
      <header class="topbar">
        <button
          class="mobile-menu-btn"
          :class="{ 'is-open': mobileOpen }"
          type="button"
          aria-label="打开导航"
          :aria-expanded="mobileOpen"
          @click="mobileOpen = !mobileOpen"
        >
          <span class="hamburger-bar" aria-hidden="true" />
        </button>
        <div class="topbar-breadcrumb">
          <el-breadcrumb separator="/">
            <el-breadcrumb-item :to="{ path: '/' }"
              >首页</el-breadcrumb-item
            >
            <el-breadcrumb-item>{{ $route.meta.title }}</el-breadcrumb-item>
          </el-breadcrumb>
        </div>
        <div class="topbar-title">{{ $route.meta.title }}</div>
        <div class="topbar-right">
          <button
            class="theme-button"
            type="button"
            :aria-label="themeButtonLabel"
            :title="themeButtonLabel"
            @click="toggleTheme"
          >
            <Sunny v-if="isDark" aria-hidden="true" />
            <Moon v-else aria-hidden="true" />
          </button>
          <router-link class="user-name" to="/account">
            <span class="iconfont icon-user" aria-hidden="true" />
            {{ session.user?.nickname || '管理员' }}
          </router-link>
          <button class="logout-btn" aria-label="退出登录" :disabled="loggingOut" @click="signOut">
            <span class="iconfont icon-logout" aria-hidden="true" />
            <span class="logout-text">退出</span>
          </button>
        </div>
      </header>

      <!-- 页面内容 -->
      <main
        id="main-content"
        class="page-main"
        :class="{ 'editor-page': route.name === 'article-editor' }"
        tabindex="-1"
      >
        <!-- appear 让刷新后的首屏也有淡入，而不只是切换页面时才有。 -->
        <router-view v-slot="{ Component }">
          <transition name="page-fade" mode="out-in" appear>
            <keep-alive :include="cachedViews" :max="10">
              <component
                :is="Component"
                :key="route.name === 'article-editor' ? route.name : route.path"
              />
            </keep-alive>
          </transition>
        </router-view>
      </main>
    </div>
  </div>
</template>

<style scoped>
.admin-shell {
  display: flex;
  height: 100vh;
  height: 100dvh;
  background-color: var(--admin-bg);
  overflow: hidden;
}

.sidebar-scrim {
  display: none;
}

/* 侧边栏 */
.sidebar {
  width: 220px;
  background-color: var(--admin-card);
  border-right: 1px solid var(--admin-border);
  display: flex;
  flex-direction: column;
  transition: width 0.25s ease;
  flex-shrink: 0;
}

.sidebar.collapsed {
  width: 60px;
}

.sidebar-logo {
  height: 64px;
  display: flex;
  align-items: center;
  justify-content: flex-start;
  gap: 12px;
  padding: 0 16px;
  border-bottom: 1px solid var(--admin-border-light);
  font-size: 16px;
  font-weight: 700;
  color: var(--admin-text-1);
  letter-spacing: 1px;
  white-space: nowrap;
  overflow: hidden;
}


.sidebar.collapsed .sidebar-logo {
  justify-content: center;
  padding: 0;
}

.sidebar-nav {
  flex: 1;
  padding: 12px 0;
  overflow-y: auto;
}

.sidebar :deep(.nav-item) {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 16px;
  color: var(--admin-text-2);
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
  transition:
    background 0.15s,
    color 0.15s;
  text-decoration: none;
  white-space: nowrap;
  overflow: hidden;
}

.sidebar :deep(.nav-item:hover) {
  background-color: var(--admin-hover);
  color: var(--admin-text-1);
}

.sidebar :deep(.nav-item.active) {
  background-color: var(--admin-accent-bg);
  color: var(--admin-accent);
  font-weight: 600;
}

.sidebar :deep(.nav-item .iconfont),
.sidebar :deep(.nav-item .el-icon) {
  width: 20px;
  height: 20px;
  font-size: 20px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.collapse-btn {
  height: 48px;
  display: flex;
  align-items: center;
  justify-content: center;
  border: none;
  border-top: 1px solid var(--admin-border);
  background: transparent;
  cursor: pointer;
  color: var(--admin-text-3);
  transition: color 0.15s;
}

.collapse-btn:hover {
  color: var(--admin-text-1);
}

/* 顶部栏 */
.main-wrapper {
  min-width: 0;
  flex: 1;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.topbar {
  height: 64px;
  background-color: var(--admin-card);
  border-bottom: 1px solid var(--admin-border-light);
  padding: 0 24px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-shrink: 0;
  gap: 16px;
}

.mobile-menu-btn,
.topbar-title {
  display: none;
}

.theme-button {
  display: grid;
  width: 40px;
  height: 40px;
  flex-shrink: 0;
  place-items: center;
  padding: 0;
  color: var(--admin-text-2);
  background: transparent;
  border: 0;
  border-radius: 50%;
  corner-shape: round;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.theme-button:hover {
  background: var(--admin-hover);
  color: var(--admin-text-1);
}

.theme-button svg {
  width: 20px;
  height: 20px;
}

.topbar-right {
  display: flex;
  align-items: center;
  gap: 12px;
}

.user-name {
  display: inline-flex;
  align-items: center;
  height: 40px;
  padding: 0 12px;
  border-radius: 12px;
  gap: 8px;
  font-size: 14px;
  color: var(--admin-text-2);
  transition: background-color 0.15s ease, color 0.15s ease;
}

.user-name:hover {
  background-color: var(--admin-hover);
  color: var(--admin-text-1);
}

.user-name .iconfont {
  font-size: 20px;
}

.logout-btn {
  display: inline-flex;
  align-items: center;
  height: 40px;
  gap: 8px;
  background: none;
  border: 1px solid var(--admin-border);
  border-radius: 12px;
  padding: 0 12px;
  font-size: 13px;
  color: var(--admin-text-2);
  cursor: pointer;
  transition: all 0.15s;
}

.logout-btn:hover {
  border-color: var(--admin-danger);
  color: var(--admin-danger);
}

/* 主内容 */
.page-main {
  flex: 1;
  overflow-y: auto;
  padding: 24px;
}

.page-main.editor-page {
  padding: 0;
  overflow: hidden;
}

/* 路由切换过渡 */
.page-fade-enter-active,
.page-fade-leave-active {
  transition:
    opacity 0.22s ease,
    transform 0.22s ease;
}

.page-fade-enter-from {
  opacity: 0;
  transform: translateY(8px);
}

.page-fade-leave-to {
  opacity: 0;
  transform: translateY(-4px);
}

@media (max-width: 1180px) {
  .sidebar {
    width: 208px;
  }

  .topbar {
    padding: 0 20px;
  }
}

@media (max-width: 1024px) {
  .sidebar {
    width: 200px;
  }

  .sidebar.collapsed {
    width: 56px;
  }

  .topbar {
    padding: 0 16px;
  }
}

@media (max-width: 768px) {
  .sidebar-scrim {
    position: fixed;
    inset: 0;
    z-index: 900;
    display: block;
    background: rgba(0, 0, 0, 0.28);
  }

  .sidebar {
    position: fixed;
    inset: 0 auto 0 0;
    z-index: 1000;
    width: min(82vw, 300px) !important;
    transform: translateX(-100%);
    box-shadow: 12px 0 32px rgba(15, 23, 42, 0.16);
    transition: transform 0.24s ease;
  }

  .sidebar.mobile-open {
    transform: translateX(0);
  }

  .sidebar.collapsed .sidebar-logo,
  .sidebar-logo {
    justify-content: flex-start;
    padding: 0 16px;
  }

  .collapse-btn {
    display: none;
  }

  .topbar {
    height: 56px;
    padding: 0 12px;
  }

  .mobile-menu-btn {
    position: relative;
    width: 40px;
    height: 40px;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    flex-shrink: 0;
    border: 1px solid var(--admin-border);
    border-radius: 12px;
    background: var(--admin-card);
    color: var(--admin-text-1);
  }

  .hamburger-bar,
  .hamburger-bar::before,
  .hamburger-bar::after {
    position: absolute;
    width: 16px;
    height: 2px;
    border-radius: 2px;
    background: currentColor;
    transition:
      transform 0.28s cubic-bezier(0.22, 1, 0.36, 1),
      background-color 0.2s ease;
  }

  .hamburger-bar::before,
  .hamburger-bar::after {
    left: 0;
    content: '';
  }

  .hamburger-bar::before {
    top: -4px;
  }

  .hamburger-bar::after {
    top: 4px;
  }

  .mobile-menu-btn.is-open .hamburger-bar {
    background-color: transparent;
  }

  .mobile-menu-btn.is-open .hamburger-bar::before {
    transform: translateY(4px) rotate(45deg);
  }

  .mobile-menu-btn.is-open .hamburger-bar::after {
    transform: translateY(-4px) rotate(-45deg);
  }

  .topbar-breadcrumb {
    display: none;
  }

  .topbar-title {
    display: block;
    flex: 1;
    min-width: 0;
    overflow: hidden;
    color: var(--admin-text-1);
    font-size: 15px;
    font-weight: 700;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .topbar-right {
    gap: 8px;
  }

  .user-name {
    max-width: 108px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .logout-btn {
    width: 40px;
    height: 40px;
    justify-content: center;
    padding: 0;
  }

  .logout-text {
    display: none;
  }

  .page-main {
    padding: 16px;
  }

  .page-main.editor-page {
    padding: 0;
  }
}

@media (max-width: 520px) {
  .topbar {
    gap: 8px;
    padding: 0 8px;
  }

  .user-name {
    max-width: 88px;
  }

  .page-main {
    padding: 12px;
  }

  .page-main.editor-page {
    padding: 0;
  }
}

.sidebar :deep(.nav-group-title) {
  padding: 12px 16px 8px;
  color: var(--admin-text-3);
  font-size: 11px;
}

.sidebar.collapsed :deep(.nav-label),
.sidebar.collapsed :deep(.nav-group-title) {
  display: none;
}

.account-link {
  border-top: 1px solid var(--admin-border);
}

.sidebar-scrim {
  padding: 0;
  border: 0;
}

@media (max-width: 768px) {
  .sidebar.collapsed :deep(.nav-label),
  .sidebar.collapsed :deep(.nav-group-title) {
    display: block;
  }
}
</style>
