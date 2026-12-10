<script setup>
import { createOnlineConnection } from './shared/online.mjs'
import { apiRoot, getOnlineTicket, getProfile, getSocialLinks, getSiteConfig, recordPageView } from './api.js'
import RequestFailure from './shared/RequestFailure.vue'
import { setRequestFailureHandler } from './shared/requestFailure.mjs'
import { computed, onBeforeUnmount, onMounted, reactive, ref, watchEffect } from 'vue'
import { createPageView, getFingerprint } from './tracking.js'
import HomeIcon from './components/HomeIcon.vue'

const requestFailure = ref(null)
const connection = createOnlineConnection({
  apiRoot, requestTicket: getOnlineTicket,
  payload: () => ({ fingerprint: getFingerprint(window), siteCode: 'home', pagePath: window.location.pathname }),
})
onMounted(connection.start)
onBeforeUnmount(connection.stop)

const resources = reactive({
  profile: { data: null, loading: true, error: '' },
  socials: { data: [], loading: true, error: '' },
  config: { data: null, loading: true, error: '' },
})
const loaders = { profile: getProfile, socials: getSocialLinks, config: getSiteConfig }
const controller = new AbortController()
const failedAvatar = ref('')
const failedIcons = reactive(new Set())
const currentYear = new Date().getFullYear()
const isMailto = (url) => /^mailto:/i.test(url || '')
const themeStorageKey = 'dl-home-theme'
const colorScheme = window.matchMedia('(prefers-color-scheme: dark)')
let preferredTheme
try {
  const savedTheme = localStorage.getItem(themeStorageKey)
  if (savedTheme === 'light' || savedTheme === 'dark') {
    preferredTheme = savedTheme
  }
} catch {
  // 禁用存储时仍允许在当前页面切换。
}
const theme = ref(preferredTheme ?? (colorScheme.matches ? 'dark' : 'light'))

const profile = computed(() => resources.profile.data)
const site = computed(() => resources.config.data)
const displayName = computed(() => profile.value?.nickname || site.value?.title || 'DriftingLeaves')
const linkGroups = computed(() => {
  const website = profile.value?.website
  const socials = resources.socials.data.filter((item) => item.url !== website)
  const coreLinks = socials.filter((item) =>
    /博客|简历|\b(?:blog|cv)\b/i.test(item.name) || /^(?:blog|boke|cv|jianli)$/i.test(item.icon || ''),
  )
  const mainLinks = (coreLinks.length ? coreLinks : socials).slice(0, 2)
  const primary = website
    ? [...mainLinks, { socialId: 'website', name: '个人网站', icon: 'globe', url: website }]
    : mainLinks

  return [
    { name: '主要入口', primary: true, items: primary },
    { name: '社交与外部链接', primary: false, items: socials.filter((item) => !mainLinks.includes(item)) },
  ]
})
const copyrightYears = computed(() => {
  const startYear = site.value?.startDate?.slice(0, 4)
  if (startYear && Number(startYear) < currentYear) {
    return `${startYear}–${currentYear}`
  }
  return String(currentYear)
})

watchEffect(() => {
  if (requestFailure.value) {
    return
  }
  document.title = `${site.value?.title || displayName.value} | 个人主页`
  document.querySelector('meta[name="description"]').content =
    site.value?.description || profile.value?.description || 'DriftingLeaves · 个人主页'
})

/** 独立加载和重试对应区域，失败不会把其他公开内容一同清空。 */
async function loadResource(name) {
  const resource = resources[name]
  resource.loading = true
  resource.error = ''

  try {
    resource.data = await loaders[name](controller.signal)
  } catch (error) {
    if (error.name !== 'AbortError') {
      resource.error = error.message
    }
  } finally {
    resource.loading = false
  }
}

function applyTheme(value) {
  theme.value = value
  document.documentElement.dataset.theme = value
}

function toggleTheme() {
  preferredTheme = theme.value === 'dark' ? 'light' : 'dark'
  applyTheme(preferredTheme)
  try {
    localStorage.setItem(themeStorageKey, preferredTheme)
  } catch {
    // 写入失败时仍保留本页偏好。
  }
}

function followSystemTheme(event) {
  if (!preferredTheme) {
    applyTheme(event.matches ? 'dark' : 'light')
  }
}

onMounted(async () => {
  applyTheme(theme.value)
  colorScheme.addEventListener('change', followSystemTheme)
  await Promise.all(Object.keys(loaders).map(loadResource))
  if (controller.signal.aborted) {
    return
  }

  // 采集失败不阻塞公开阅读；重试内容请求不会重复写入浏览记录。
  try {
    const payload = createPageView(
      getFingerprint(window),
      window.location.pathname,
      document.title,
      document.referrer,
    )
    await recordPageView(payload, controller.signal)
  } catch (error) {
    if (error.name !== 'AbortError') {
      console.warn('主页浏览统计未完成：', error.message)
    }
  }
})

onBeforeUnmount(() => {
  controller.abort()
  colorScheme.removeEventListener('change', followSystemTheme)
})
setRequestFailureHandler((error) => {
  requestFailure.value ??= error
  connection.stop()
})
onBeforeUnmount(() => setRequestFailureHandler())
</script>

<template>
  <RequestFailure v-if="requestFailure" :error="requestFailure" />
  <div v-else>
    <a class="skip-link" href="#home">跳至主页内容</a>
    <div class="home-container">
      <main id="home" class="card" tabindex="-1" aria-label="个人主页">
        <button type="button" class="theme-button"
          :aria-label="theme === 'dark' ? '切换浅色主题' : '切换深色主题'"
          :title="theme === 'dark' ? '切换浅色主题' : '切换深色主题'" @click="toggleTheme">
          <HomeIcon :name="theme === 'dark' ? 'sun' : 'moon'" />
        </button>
        <section class="profile" aria-label="个人介绍" :aria-busy="resources.profile.loading">
          <div class="avatar-container" :class="{ skeleton: resources.profile.loading }">
            <img v-if="profile?.avatar && failedAvatar !== profile.avatar"
              :src="profile.avatar" :alt="`${profile.nickname}的头像`" referrerpolicy="no-referrer"
              @error="failedAvatar = profile.avatar" />
            <span v-else-if="!resources.profile.loading" class="avatar-placeholder" aria-hidden="true">
              {{ Array.from(displayName)[0] }}
            </span>
          </div>

          <template v-if="resources.profile.loading">
            <h1 class="sr-only" role="status">正在加载主页</h1>
            <!-- 资料返回前用骨架屏占住标题和简介的位置。 -->
            <div class="profile-skeleton" aria-hidden="true">
              <span class="skeleton skeleton-title"></span>
              <span class="skeleton skeleton-text"></span>
              <span class="skeleton skeleton-text short"></span>
            </div>
          </template>
          <div v-else-if="resources.profile.error" class="feedback" role="status">
            <h1>{{ displayName }}</h1>
            <p>个人资料加载失败：{{ resources.profile.error }}</p>
            <button type="button" @click="loadResource('profile')">重新加载个人资料</button>
          </div>
          <template v-else-if="profile">
            <h1>{{ profile.nickname }}</h1>
            <p v-if="profile.tagline" class="tagline">{{ profile.tagline }}</p>
            <p v-if="profile.description" class="description">{{ profile.description }}</p>
            <p v-if="profile.location" class="location">
              <HomeIcon name="location" />{{ profile.location }}
            </p>
            <div v-if="profile.githubUrl || profile.publicEmail" class="contacts" aria-label="公开联系方式">
              <a v-if="profile.githubUrl" :href="profile.githubUrl" target="_blank" rel="noopener noreferrer">
                <HomeIcon name="github" />GitHub
              </a>
              <a v-if="profile.publicEmail" :href="`mailto:${encodeURIComponent(profile.publicEmail)}`">
                <HomeIcon name="mail" />{{ profile.publicEmail }}
              </a>
            </div>
          </template>
          <template v-else>
            <h1>{{ displayName }}</h1>
            <p class="empty-state" role="status">站长资料暂未配置。</p>
          </template>
        </section>

        <section class="social-section" aria-label="站点与社交链接" :aria-busy="resources.socials.loading">
          <template v-for="group in linkGroups" :key="group.name">
            <nav v-if="group.items.length" :class="group.primary ? 'primary-links' : 'links'" :aria-label="group.name">
              <a v-for="(item, index) in group.items" :key="item.socialId"
                class="link" :class="{ 'primary-link': group.primary }" :href="item.url"
                :target="isMailto(item.url) ? undefined : '_blank'"
                :rel="isMailto(item.url) ? undefined : 'noopener noreferrer'"
                :style="{ '--link-index': Math.min(index, 10) }">
                <img v-if="/^https?:\/\//i.test(item.icon || '') && !failedIcons.has(item.icon)"
                  class="social-icon" :src="item.icon" alt="" loading="lazy" referrerpolicy="no-referrer"
                  @error="failedIcons.add(item.icon)" />
                <HomeIcon v-else :name="item.icon || 'link'" />
                <span>{{ item.name }}</span>
              </a>
            </nav>
          </template>
          <template v-if="resources.socials.loading">
            <p class="sr-only" role="status">正在加载社交链接…</p>
            <div v-if="!profile?.website" class="primary-links" aria-hidden="true">
              <span v-for="index in 2" :key="index" class="skeleton skeleton-primary-link"></span>
            </div>
            <div class="links" aria-hidden="true">
              <span v-for="index in 2" :key="index" class="skeleton skeleton-link"></span>
            </div>
          </template>
          <div v-else-if="resources.socials.error" class="feedback" role="status">
            <p>社交链接加载失败：{{ resources.socials.error }}</p>
            <button type="button" @click="loadResource('socials')">重新加载社交链接</button>
          </div>
          <p v-else-if="!resources.socials.data.length && !profile?.website" class="empty-state" role="status">
            暂无公开站点与社交链接。
          </p>
        </section>

        <footer :aria-busy="resources.config.loading">
          <p v-if="resources.config.loading" class="sr-only" role="status">正在加载站点信息…</p>
          <div v-else-if="resources.config.error" class="feedback config-status" role="status">
            <p>站点信息加载失败：{{ resources.config.error }}</p>
            <button type="button" @click="loadResource('config')">重新加载站点信息</button>
          </div>
          <div class="beian-info">
            <span class="brand-mark" aria-hidden="true">
              <svg viewBox="0 0 48 48" width="20" height="20">
                <rect width="48" height="48" rx="12" fill="currentColor" />
                <path d="M13 30C10 16 24 11 36 12c1 12-4 26-18 23m-4 1 16-18m-8 9v-8m0 8h8" fill="none" stroke="var(--brand-mark-stroke, #fafafa)" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" />
              </svg>
            </span>
            <span v-if="site?.publicSecurityRecord">{{ site.publicSecurityRecord }}</span>
            <a v-if="site?.icp" href="https://beian.miit.gov.cn/" target="_blank" rel="noopener noreferrer">
              {{ site.icp }}
            </a>
            <span>© {{ copyrightYears }} {{ displayName }}.</span>
          </div>
        </footer>
      </main>
    </div>
  </div>
</template>
