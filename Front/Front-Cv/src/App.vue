<script setup>
import { createOnlineConnection } from './shared/online.mjs'
import { apiRoot } from './utils/request.js'
import { getProfile, getSocialLinks } from './api/personalInfo.js'
import { getExperiences } from './api/experience.js'
import { getSkills } from './api/skill.js'
import { getOnlineTicket, recordPageView } from './api/analytics.js'
import { createPageView, getFingerprint } from './tracking.js'
import RequestFailure from './shared/RequestFailure.vue'
import { setRequestFailureHandler } from './shared/requestFailure.mjs'
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import BatchControls from './components/BatchControls.vue'
import CvIcon from './components/CvIcon.vue'
import ExperienceSection from './components/ExperienceSection.vue'
import { vReveal } from './reveal.js'

const connection = createOnlineConnection({
  apiRoot, requestTicket: getOnlineTicket,
  payload: () => ({ fingerprint: getFingerprint(), siteCode: 'cv', pagePath: window.location.pathname }),
})
onMounted(connection.start)
onBeforeUnmount(connection.stop)

const resources = reactive({
  profile: { data: null, loading: true, error: '' },
  socials: { data: [], loading: true, error: '' },
  experiences: { data: [], loading: true, error: '' },
  skills: { data: [], loading: true, error: '' },
})
const loaders = { profile: getProfile, socials: getSocialLinks, experiences: getExperiences, skills: getSkills }
const labels = { profile: '个人资料', socials: '社交链接', experiences: '简历经历', skills: '专业技能' }
const controller = new AbortController()
const themeStorageKey = 'dl-cv-theme'
const colorScheme = window.matchMedia('(prefers-color-scheme: dark)')
let preferredTheme
try {
  const savedTheme = localStorage.getItem(themeStorageKey)
  if (savedTheme === 'light' || savedTheme === 'dark') {
    preferredTheme = savedTheme
  }
} catch {
  // 浏览器禁用存储时仍允许本页切换。
}
const theme = ref(preferredTheme ?? (colorScheme.matches ? 'dark' : 'light'))
const themeButton = ref(null)
const failedAvatar = ref('')
const failedSocialIcons = reactive(new Set())
const failedSkillIcons = reactive(new Set())
const batchSizes = { education: 5, work: 5, projects: 3, skills: 5 }
const visibleCounts = ref({ ...batchSizes })
const hasExpandedSections = computed(() => Object.keys(batchSizes).some((id) => visibleCounts.value[id] > batchSizes[id]))
const isImageIcon = (icon) => /^https?:/i.test(icon || '')
const isMailto = (url) => /^mailto:/i.test(url || '')

/** 归一化链接地址，用于过滤联系栏与社交链接中的重复入口。 */
function normalizeLinkKey(url) {
  if (!url) {
    return ''
  }
  if (isMailto(url)) {
    const raw = url.slice(7).trim()
    try {
      return `mailto:${decodeURIComponent(raw).toLowerCase()}`
    } catch {
      return `mailto:${raw.toLowerCase()}`
    }
  }
  try {
    const parsed = new URL(/^https?:\/\//i.test(url) ? url : `https://${url}`)
    return `${parsed.origin}${parsed.pathname.replace(/\/$/, '')}${parsed.search}${parsed.hash}`
  } catch {
    return url
  }
}

/** 头部联系栏：固定展示 QQ 与个人资料中的邮箱、GitHub、网站，与关于页联系我保持一致。 */
const contactLinks = computed(() => {
  const profile = resources.profile.data
  if (!profile) {
    return []
  }
  const links = [
    {
      key: 'qq',
      name: 'QQ 2386782347',
      icon: 'chat',
      url: '',
    },
  ]
  if (profile.publicEmail) {
    links.push({
      key: 'email',
      name: profile.publicEmail,
      icon: 'mail',
      url: `mailto:${encodeURIComponent(profile.publicEmail)}`,
    })
  }
  if (profile.githubUrl) {
    links.push({
      key: 'github',
      name: profile.githubUrl.replace(/^https?:\/\/(www\.)?github\.com\//i, '').replace(/\/$/, '') || 'GitHub',
      icon: 'github',
      url: profile.githubUrl,
    })
  }
  if (profile.website) {
    links.push({
      key: 'website',
      name: profile.website.replace(/^https?:\/\//i, '').replace(/\/$/, ''),
      icon: 'globe',
      url: /^https?:\/\//i.test(profile.website) ? profile.website : `https://${profile.website}`,
    })
  }
  return links
})

/** 社交链接胶囊：保留后台配置的 GitHub、博客等入口，仅过滤简历页自身、重复邮箱及列表内重复地址。 */
const socialLinks = computed(() => {
  const publicEmail = resources.profile.data?.publicEmail
  const seen = new Set(publicEmail ? [normalizeLinkKey(`mailto:${publicEmail}`)] : [])
  return resources.socials.data.filter((link) => {
    if (link.name === '简历') {
      return false
    }
    const key = normalizeLinkKey(link.url)
    if (!key || seen.has(key)) {
      return false
    }
    seen.add(key)
    return true
  })
})

const experienceGroups = computed(() => [
  { id: 'education', title: '教育经历', icon: 'education', type: 0 },
  { id: 'work', title: '实习 & 工作经历', icon: 'work', type: 1 },
  { id: 'projects', title: '项目经历', icon: 'project', type: 2 },
].map((group) => ({
  ...group,
  items: resources.experiences.data.filter((item) => item.experienceType === group.type),
})).filter((group) => group.items.length > 0))

const hasContent = computed(() => resources.profile.data !== null
  || resources.experiences.data.length > 0 || resources.skills.data.length > 0)
const canPrint = computed(() => hasContent.value
  && Object.values(resources).every((resource) => !resource.loading && !resource.error))

/** 每个数据区独立加载与重试，部分失败不会隐藏其他已成功内容。 */
async function loadResource(name) {
  const resource = resources[name]
  resource.loading = true
  resource.error = ''

  try {
    resource.data = await loaders[name](controller.signal)
    if (name === 'profile' && resource.data && !requestFailure.value) {
      document.title = `${resource.data.nickname} · 在线简历`
    }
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

function collapseAll() {
  visibleCounts.value = { ...batchSizes }
  themeButton.value.focus({ preventScroll: true })
}

function printResume() {
  window.print()
}

onMounted(async () => {
  applyTheme(theme.value)
  colorScheme.addEventListener('change', followSystemTheme)
  await Promise.all(Object.keys(loaders).map(loadResource))
  if (controller.signal.aborted) {
    return
  }

  // 采集失败不阻塞简历阅读；手动重试区块加载不会重复写入浏览记录。
  try {
    const payload = createPageView(
      getFingerprint(),
      window.location.pathname,
      document.title,
      document.referrer,
    )
    await recordPageView(payload, controller.signal)
  } catch (error) {
    if (error.name !== 'AbortError') {
      console.warn('简历浏览统计未完成：', error.message)
    }
  }
})

onBeforeUnmount(() => {
  controller.abort()
  colorScheme.removeEventListener('change', followSystemTheme)
})
const requestFailure = ref(null)
setRequestFailureHandler((error) => {
  requestFailure.value ??= error
  connection.stop()
})
onBeforeUnmount(() => setRequestFailureHandler())
</script>

<template>
  <RequestFailure v-if="requestFailure" :error="requestFailure" />
  <div v-else>
    <a class="skip-link no-print" href="#resume">跳至简历内容</a>

    <main id="resume" class="cv-page" tabindex="-1">
      <div class="resume-bar no-print">
        <nav v-if="experienceGroups.length || resources.skills.data.length" class="section-nav" aria-label="简历章节">
          <a v-for="group in experienceGroups" :key="group.id" :href="`#${group.id}`">{{ group.title }}</a>
          <a v-if="resources.skills.data.length" href="#skills">专业技能</a>
        </nav>
        <div class="toolbar" role="group" aria-label="简历工具">
          <button v-if="hasExpandedSections" type="button" class="bar-button collapse-all" @click="collapseAll">
            <CvIcon name="collapse" />全部收起
          </button>
          <button ref="themeButton" type="button" class="bar-button icon-button"
            :aria-label="theme === 'dark' ? '切换浅色主题' : '切换深色主题'"
            :title="theme === 'dark' ? '切换浅色主题' : '切换深色主题'" @click="toggleTheme">
            <CvIcon :name="theme === 'dark' ? 'sun' : 'moon'" />
          </button>
          <button type="button" class="bar-button icon-button" aria-label="打印 / 导出 PDF" title="打印 / 导出 PDF"
            :disabled="!canPrint" @click="printResume"><CvIcon name="print" /></button>
        </div>
      </div>

      <header class="hero">
        <template v-if="resources.profile.data">
          <img
            v-if="resources.profile.data.avatar && failedAvatar !== resources.profile.data.avatar"
            :src="resources.profile.data.avatar"
            alt="个人头像"
            class="avatar"
            referrerpolicy="no-referrer"
            @error="failedAvatar = resources.profile.data.avatar"
          />
          <h1>{{ resources.profile.data.nickname }}</h1>
          <p v-if="resources.profile.data.tagline" class="tagline">{{ resources.profile.data.tagline }}</p>
        </template>
        <!-- 个人资料加载中显示骨架屏，避免内容突然出现。 -->
        <div v-else-if="resources.profile.loading" class="hero-skeleton no-print" aria-hidden="true">
          <span class="skeleton skeleton-avatar"></span>
          <span class="skeleton skeleton-title"></span>
          <span class="skeleton skeleton-text"></span>
        </div>
        <template v-else>
          <h1>在线简历</h1>
          <p v-if="!resources.profile.error" class="muted">个人资料尚未公开</p>
        </template>
        <ul v-if="contactLinks.length" class="contact-list" aria-label="公开联系方式">
          <li v-for="link in contactLinks" :key="link.key">
            <a
              v-if="link.url"
              :href="link.url"
              :target="isMailto(link.url) ? undefined : '_blank'"
              :rel="isMailto(link.url) ? undefined : 'noopener noreferrer'"
            >
              <CvIcon :name="link.icon" />{{ link.name }}
            </a>
            <template v-else>
              <CvIcon :name="link.icon" />{{ link.name }}
            </template>
          </li>
        </ul>
        <ul v-if="socialLinks.length" class="contact-list social-pill-list" aria-label="社交链接">
          <li v-for="link in socialLinks" :key="link.socialId ?? link.name">
            <a
              :href="link.url"
              :target="isMailto(link.url) ? undefined : '_blank'"
              :rel="isMailto(link.url) ? undefined : 'noopener noreferrer'"
            >
              <img
                v-if="isImageIcon(link.icon) && !failedSocialIcons.has(link.icon)"
                :src="link.icon"
                alt=""
                referrerpolicy="no-referrer"
                @error="failedSocialIcons.add(link.icon)"
              />
              <CvIcon v-else :name="isImageIcon(link.icon) ? 'link' : (link.icon || 'link')" />{{ link.name }}
            </a>
          </li>
        </ul>
      </header>

      <div class="resource-status" aria-live="polite">
        <template v-for="(resource, name) in resources" :key="name">
          <!-- 加载进度由骨架屏展示，这里只给读屏软件播报。 -->
          <p v-if="resource.loading" class="sr-only" role="status">正在加载{{ labels[name] }}…</p>
          <div v-else-if="resource.error" class="error-message" role="alert">
            <p>{{ labels[name] }}加载失败：{{ resource.error }}</p>
            <button type="button" @click="loadResource(name)">重新加载{{ labels[name] }}</button>
          </div>
        </template>
      </div>

      <div v-if="resources.experiences.loading && !resources.experiences.data.length"
        class="resume-section skeleton-group no-print" aria-hidden="true">
        <span class="skeleton skeleton-heading"></span>
        <ol class="timeline">
          <li v-for="index in 2" :key="index" class="timeline-item">
            <div class="experience-card skeleton-card">
              <span class="skeleton skeleton-logo"></span>
              <div class="skeleton-lines">
                <span class="skeleton skeleton-line"></span>
                <span class="skeleton skeleton-line short"></span>
              </div>
            </div>
          </li>
        </ol>
      </div>

      <ExperienceSection v-for="group in experienceGroups" :id="group.id" :key="group.id"
        v-model:visible-count="visibleCounts[group.id]"
        :title="group.title" :icon="group.icon" :items="group.items" :batch-size="batchSizes[group.id]" />
      <p v-if="!resources.experiences.loading && !resources.experiences.error && !resources.experiences.data.length"
        v-reveal class="empty-message">暂无公开的教育、工作或项目经历。</p>

      <section id="skills" class="resume-section" aria-labelledby="skills-title">
        <h2 id="skills-title" v-reveal class="section-title"><CvIcon name="code" />专业技能</h2>
        <ul v-if="resources.skills.data.length" id="skills-list" class="skill-list">
          <li v-for="(skill, index) in resources.skills.data" :key="skill.skillId" v-reveal class="skill-row"
            :class="{ 'batch-hidden': index >= visibleCounts.skills }"
            :style="{ '--reveal-index': index % batchSizes.skills }"
            :tabindex="index >= batchSizes.skills ? -1 : undefined">
            <img
              v-if="isImageIcon(skill.icon) && !failedSkillIcons.has(skill.icon)"
              :src="skill.icon"
              alt=""
              class="skill-logo"
              loading="lazy"
              referrerpolicy="no-referrer"
              @error="failedSkillIcons.add(skill.icon)"
            />
            <div v-else-if="skill.icon && !isImageIcon(skill.icon)" class="skill-logo skill-initial"><CvIcon :name="skill.icon" /></div>
            <div v-else class="skill-logo skill-initial" aria-hidden="true">{{ Array.from(skill.name)[0] }}</div>
            <div class="skill-info"><h3>{{ skill.name }}</h3><p v-if="skill.description">{{ skill.description }}</p></div>
          </li>
        </ul>
        <ul v-else-if="resources.skills.loading" class="skill-list skeleton-group no-print" aria-hidden="true">
          <li v-for="index in 3" :key="index" class="skill-row skeleton-card">
            <span class="skeleton skeleton-logo"></span>
            <div class="skeleton-lines">
              <span class="skeleton skeleton-line"></span>
              <span class="skeleton skeleton-line short"></span>
            </div>
          </li>
        </ul>
        <p v-else-if="!resources.skills.error" v-reveal class="empty-message">暂无公开的技能。</p>
        <BatchControls v-model="visibleCounts.skills" list-id="skills-list" title="专业技能"
          :total="resources.skills.data.length" :batch-size="batchSizes.skills" />
      </section>

      <footer v-reveal class="page-footer">
        <span class="brand-mark-wrap">
          <span class="brand-mark" aria-hidden="true">
            <svg viewBox="0 0 48 48" width="20" height="20">
              <rect width="48" height="48" rx="12" fill="currentColor" />
              <path d="M13 30C10 16 24 11 36 12c1 12-4 26-18 23m-4 1 16-18m-8 9v-8m0 8h8" fill="none" stroke="var(--brand-mark-stroke, #fafafa)" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
          </span>
          <span class="sr-only">Drifting Leaves</span>
        </span>
        <span>在线简历</span>
      </footer>
    </main>
  </div>
</template>
