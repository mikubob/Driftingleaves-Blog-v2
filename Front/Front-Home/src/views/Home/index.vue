<script setup>
import { createOnlineConnection } from '../../utils/online.mjs'
import { apiRoot } from '../../utils/request.js'
import { getOnlineTicket, recordPageView } from '../../api/analytics.js'
import { getProfile } from '../../api/personalInfo.js'
import { getSocialLinks } from '../../api/socialMedia.js'
import { getSiteConfig } from '../../api/systemConfig.js'
import RequestFailure from '../../components/RequestFailure.vue'
import { setRequestFailureHandler } from '../../utils/requestFailure.mjs'
import {
  computed,
  onBeforeMount,
  onBeforeUnmount,
  onMounted,
  reactive,
  ref,
  watchEffect,
  watchSyncEffect
} from 'vue'
import { getFingerprint } from '../../utils/tracking.js'
import { useThemeStore } from '../../stores/index.js'

const requestFailure = ref(null)
// 1. 创建连接时只注册取票参数，每次重连再读取当前访客信息。
function currentVisit() {
  return { fingerprint: getFingerprint(window), pagePath: window.location.pathname }
}

const connection = createOnlineConnection({
  apiRoot,
  requestTicket: getOnlineTicket,
  payload: currentVisit
})
// 2. 挂载后开始连接，卸载时停止心跳和重连。
onMounted(connection.start)
onBeforeUnmount(connection.stop)

const resources = reactive({
  profile: { data: null, loading: false, error: '' },
  socials: { data: [], loading: false, error: '' },
  config: { data: null, loading: false, error: '' }
})
const loaders = { profile: getProfile, socials: getSocialLinks, config: getSiteConfig }
const controller = new AbortController()
const failedAvatar = ref('')
const failedIcons = reactive(new Set())
const currentYear = new Date().getFullYear()

/**
 * 判断是否应交给邮件客户端打开。
 * @param {string} url 社交链接地址
 * @returns {boolean} 是否为邮件链接
 */
const isMailto = (url) => /^mailto:/i.test(url || '')
const themeStore = useThemeStore()
// 同步更新根元素主题，避免切换时短暂显示旧配色。
watchSyncEffect(() => {
  document.documentElement.dataset.theme = themeStore.theme
})

const profile = computed(() => resources.profile.data)
const site = computed(() => resources.config.data)
const displayName = computed(() => profile.value?.nickname || site.value?.title || 'DriftingLeaves')

/**
 * 根据建站日期计算版权年份，缺少有效起始年份时只显示今年。
 * @returns {import('vue').ComputedRef<string>} 版权年份文本
 */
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

/**
 * 独立加载或重试指定区域，保留其他区域的内容。
 * @param {'profile'|'socials'|'config'} name 资源名称
 * @returns {Promise<void>} 完成该区域的数据和错误状态更新
 */
async function loadResource(name) {
  const resource = resources[name]
  // 1. 首次渲染前与手动重试共用入口，连续触发时只允许一个在途请求。
  if (resource.loading || controller.signal.aborted) {
    return
  }
  resource.loading = true
  resource.error = ''

  try {
    // 2. 使用页面共用的取消信号，卸载导致的取消无需提示。
    const data = await loaders[name](controller.signal)
    if (controller.signal.aborted) {
      return
    }
    resource.data = data
  } catch (error) {
    if (!controller.signal.aborted) {
      resource.error = error.message
    }
  } finally {
    if (!controller.signal.aborted) {
      resource.loading = false
    }
  }
}

/**
 * 同步系统主题并加载主页内容，随后记录本次访问。
 * @returns {Promise<void>} 完成首轮加载和浏览统计处理
 */
async function loadHome() {
  // 1. 监听系统主题变化，并行请求资料、社交链接和站点配置。
  themeStore.startSync()
  await Promise.all(Object.keys(loaders).map(loadResource))
  // 2. 各区域加载结束后检查页面是否仍在，避免卸载后上报。
  if (controller.signal.aborted) {
    return
  }

  // 3. 使用更新后的标题上报一次，单独重试某个区域不会重复计数。
  try {
    await recordPageView(
      { ...currentVisit(), pageTitle: document.title, referer: document.referrer },
      controller.signal
    )
  } catch (error) {
    if (error.name !== 'AbortError') {
      console.warn('主页浏览统计未完成', error.status ?? error.name)
    }
  }
}

onBeforeMount(loadHome)
onBeforeUnmount(() => {
  controller.abort()
  themeStore.stopSync()
})

/**
 * 保留首次触发错误页的异常，同时停止在线统计。
 * @param {Error} error 请求失败原因
 * @returns {void}
 */
function handleRequestFailure(error) {
  requestFailure.value ??= error
  // 进入全屏错误页后不再更新区块或上报本次浏览。
  controller.abort()
  connection.stop()
}

setRequestFailureHandler(handleRequestFailure)
onBeforeUnmount(() => setRequestFailureHandler())
</script>

<template>
  <RequestFailure v-if="requestFailure" :error="requestFailure" />
  <div v-else>
    <a class="skip-link" href="#home">跳至主页内容</a>
    <div class="home-container">
      <main id="home" class="card" tabindex="-1" aria-label="个人主页">
        <button
          type="button"
          class="theme-button"
          :aria-label="themeStore.theme === 'dark' ? '切换浅色主题' : '切换深色主题'"
          :title="themeStore.theme === 'dark' ? '切换浅色主题' : '切换深色主题'"
          @click="themeStore.toggleTheme"
        >
          <HomeIcon :name="themeStore.theme === 'dark' ? 'sun' : 'moon'" />
        </button>
        <section class="profile" aria-label="个人介绍" :aria-busy="resources.profile.loading">
          <div class="avatar-container" :class="{ skeleton: resources.profile.loading }">
            <img
              v-if="profile?.avatar && failedAvatar !== profile.avatar"
              :src="profile.avatar"
              :alt="`${profile.nickname}的头像`"
              referrerpolicy="strict-origin-when-cross-origin"
              @error="failedAvatar = profile.avatar"
            />
            <span
              v-else-if="!resources.profile.loading"
              class="avatar-placeholder"
              aria-hidden="true"
            >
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
            <p v-if="profile.tagline || profile.description" class="tagline">
              {{ profile.tagline || profile.description }}
            </p>
          </template>
          <template v-else>
            <h1>{{ displayName }}</h1>
            <p class="empty-state" role="status">站长资料暂未配置。</p>
          </template>
        </section>

        <section
          class="social-section"
          aria-label="社交链接"
          :aria-busy="resources.socials.loading"
        >
          <template v-if="resources.socials.loading">
            <p class="sr-only" role="status">正在加载社交链接…</p>
            <div class="links" aria-hidden="true">
              <span v-for="index in 4" :key="index" class="skeleton skeleton-link"></span>
            </div>
          </template>
          <div v-else-if="resources.socials.error" class="feedback" role="status">
            <p>社交链接加载失败：{{ resources.socials.error }}</p>
            <button type="button" @click="loadResource('socials')">重新加载社交链接</button>
          </div>
          <nav v-else-if="resources.socials.data.length" class="links" aria-label="站点与社交导航">
            <a
              v-for="(item, index) in resources.socials.data"
              :key="item.socialId"
              class="link"
              :href="item.url"
              :target="isMailto(item.url) ? undefined : '_blank'"
              :rel="isMailto(item.url) ? undefined : 'noopener noreferrer'"
              :style="{ '--link-index': Math.min(index, 10) }"
            >
              <img
                v-if="/^https?:\/\//i.test(item.icon || '') && !failedIcons.has(item.icon)"
                class="social-icon"
                :src="item.icon"
                alt=""
                loading="lazy"
                referrerpolicy="strict-origin-when-cross-origin"
                @error="failedIcons.add(item.icon)"
              />
              <HomeIcon v-else :name="item.icon || 'link'" />
              <span>{{ item.name }}</span>
            </a>
          </nav>
          <p v-else class="empty-state" role="status">暂无公开社交链接。</p>
        </section>

        <footer :aria-busy="resources.config.loading">
          <p v-if="resources.config.loading" class="sr-only" role="status">正在加载站点信息…</p>
          <div v-else-if="resources.config.error" class="feedback config-status" role="status">
            <p>站点信息加载失败：{{ resources.config.error }}</p>
            <button type="button" @click="loadResource('config')">重新加载站点信息</button>
          </div>
          <div class="beian-info">
            <template v-if="site?.publicSecurityRecord">
              <span>{{ site.publicSecurityRecord }}</span>
              <span class="beian-divider" aria-hidden="true">|</span>
            </template>
            <template v-if="site?.icp">
              <a href="https://beian.miit.gov.cn/" target="_blank" rel="noopener noreferrer">
                {{ site.icp }}
              </a>
              <span class="beian-divider" aria-hidden="true">|</span>
            </template>
            <span>© {{ copyrightYears }} {{ displayName }}.</span>
          </div>
        </footer>
      </main>
    </div>
  </div>
</template>
